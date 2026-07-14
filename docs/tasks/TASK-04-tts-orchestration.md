# TASK-04 TTS/STT 상호 배제와 생명주기 정리

## 목표

분석 결과를 한국어 TTS로 읽고, 재생 중에는 STT와 음성 촬영 명령을 완전히 멈춘다. 낭독 완료 후 스트림이 여전히 활성 상태일 때만 STT를 자동 재개한다.

선행 Task: TASK-02, TASK-03  
체크리스트: [TASK-04](../checklist/TASK-04-tts-orchestration.md)

## 범위

- `TextToSpeechController` 초기화, 언어 확인, speak/stop/shutdown
- 분석 성공 → UI 갱신 → STT 중지 → TTS → 조건부 STT 재개의 순서 보장
- TTS 오류, 화면 이탈, 스트림/세션 상태 변화 시 정리
- `InteractionPhase.SPEAKING` 중 음성 명령 차단

## 구현 지침

1. TTS를 controller로 감싼다.
   - `TextToSpeech` 초기화 성공과 `ko-KR` 지원 여부를 명시적 결과로 노출한다.
   - 고유 utterance ID로 진행 상태를 추적한다.
   - `UtteranceProgressListener`의 콜백을 ViewModel 이벤트로 변환한다.
2. 실행 순서를 고정한다.
   - 분석 성공 결과를 UI에 먼저 표시한다.
   - STT의 `stopListening()`/`cancel()`과 예약된 자동 재시작을 취소한 뒤 TTS를 시작한다.
   - `SPEAKING` 상태에서는 수신된 STT 이벤트를 무시하고 촬영 명령을 실행하지 않는다.
3. 완료/오류를 처리한다.
   - `onDone` 후 현재 스트림이 `STREAMING`이고 화면이 활성 상태이며 마이크 권한이 있을 때만 STT를 재개한다.
   - 복구 가능한 TTS 오류도 같은 조건으로 STT를 재개하되 사용자에게 텍스트 결과는 유지한다.
   - 한국어 TTS 미지원은 분석 성공을 실패로 바꾸지 않고 `음성 읽기를 지원하지 않는 기기입니다.`라고 안내한다.
4. 자원을 정리한다.
   - 세션 `PAUSED`/terminal stop, 스트림 `STOPPED`/`CLOSED`, fold/doff, 화면 이탈에서 STT/TTS/네트워크 작업을 중지한다.
   - `onCleared()`에서 TTS `stop()`과 `shutdown()`을 호출한다.
   - 세션이 재개되기 전 임의로 스트림을 재생성하지 않고 관찰된 상태를 따른다.

## 로그와 사용자 메시지

- `D/FoodVoice tts_started utteranceId=...`
- `D/FoodVoice stt_suspended reason=tts`
- `D/FoodVoice tts_completed utteranceId=...`
- `D/FoodVoice stt_resumed reason=tts_done`
- `W/FoodVoice stt_not_resumed streamState=...`
- `E/FoodVoice tts_failed category=init|language|speak`

분석 결과 텍스트는 TTS 실패와 무관하게 화면에 남겨 사용자가 읽을 수 있어야 한다.

## 테스트

- fake TTS 시작 직전에 STT 중지와 재시작 예약 취소가 호출된다.
- `SPEAKING` 중 fake STT final 명령이 들어와도 촬영하지 않는다.
- fake TTS 완료 후 `STREAMING`일 때만 STT가 1회 재개된다.
- TTS 완료 전에 스트림이 중지되면 STT가 재개되지 않는다.
- 한국어 미지원/초기화 실패에도 음식 결과 UI가 유지된다.
- fold/doff, 화면 이탈, `onCleared()`에서 controller와 진행 중 호출이 정리된다.

## 완료 기준

- TTS 음성이 자체 음성 명령으로 재입력되어 촬영을 유발하지 않는다.
- 낭독 종료 후 유효한 스트리밍 화면에서 다시 음성 명령을 받을 수 있다.
- 스트림 종료 후 백그라운드 STT/TTS가 남지 않는다.

## 사용자 확인 절차

1. 음성 명령으로 음식 분석을 성공시킨다.
2. 결과가 화면에 먼저 나타난 뒤 TTS가 시작되는지 확인한다.
3. TTS 재생 중 `사진 찍어줘`라고 말해도 새 촬영이 시작되지 않는지 확인한다.
4. TTS 종료 뒤 듣기 상태가 자동으로 돌아오는지 확인한다.
5. TTS 도중 스트림 중지와 Mock 글래스 fold/doff를 각각 실행해 모든 음성이 멈추는지 확인한다.
6. 한국어 TTS를 사용할 수 없는 조건에서 텍스트 결과와 안내가 유지되는지 확인한다.
