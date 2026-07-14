# TASK-02 STT 연속 듣기와 음성 촬영 명령

## 목표

Android `SpeechRecognizer`로 한국어 음성을 계속 인식하고 문구를 화면에 표시한다. 최종 인식 결과가 정규화된 `사진찍어줘`와 정확히 일치할 때 TASK-01의 공통 촬영 진입점을 한 번만 호출한다.

선행 Task: TASK-01  
체크리스트: [TASK-02](../checklist/TASK-02-stt-voice-command.md)

## 범위

- `RECORD_AUDIO` Manifest/런타임 권한
- `SpeechRecognizerController`와 인식 이벤트 모델
- partial/final 문구, 듣기 상태, 오류 UI
- 스트림 상태에 따른 듣기 시작/중지/재시작
- 명령 정규화와 `requestCapture(VOICE)` 연결

## 구현 지침

1. 권한을 추가한다.
   - Android 마이크 권한은 DAT 카메라 권한과 별개로 요청한다.
   - 마이크 권한을 거부해도 스트리밍과 화면 버튼 촬영은 유지한다.
2. `SpeechRecognizerController`를 만든다.
   - 생성, 호출, `destroy()`는 메인 스레드에서 수행한다.
   - `RecognizerIntent` 기본 언어는 `ko-KR`로 설정한다.
   - partial, final, recoverable error, terminal error를 ViewModel이 구분할 수 있는 이벤트로 노출한다.
3. 명령을 제한적으로 판정한다.
   - 공백과 구두점 제거 후 `사진찍어줘`와 정확히 같은 final 결과만 실행한다.
   - partial 결과는 UI만 갱신하고 절대 촬영하지 않는다.
   - STT 세션 ID 또는 짧은 디바운스로 동일 final 중복 전달을 막는다.
4. 생명주기와 연결한다.
   - 스트림이 `STREAMING`일 때 듣기를 시작한다.
   - 세션 `PAUSED`, 스트림 `STOPPED`/`CLOSED`, 화면 이탈에서는 중지한다.
   - `NO_MATCH`, `SPEECH_TIMEOUT`은 짧은 지연 뒤 재시작하되 연속 오류는 사용자 재시도 상태로 전환한다.
   - 권한 오류와 클라이언트 오류는 무한 재시작하지 않는다.
5. UI를 추가한다.
   - 현재 인식 문구, 듣는 중 여부, 권한/오류 안내를 영상 영역을 과도하게 가리지 않도록 표시한다.

## 로그와 사용자 메시지

- `D/FoodVoice stt_started session=...`
- `D/FoodVoice command_matched session=...` — 실제 음성 원문은 기본적으로 로그에 남기지 않는다.
- `W/FoodVoice stt_restarting reason=no_match attempt=...`
- `E/FoodVoice stt_stopped category=permission|client|repeated_error`
- 마이크 거부: `마이크 권한이 없어 음성 명령을 사용할 수 없습니다. 카메라 버튼은 계속 사용할 수 있습니다.`
- 연속 오류: `음성 인식을 시작하지 못했습니다. 마이크 상태를 확인하고 다시 시도해 주세요.`

## 테스트

- `사진 찍어줘`, `사진찍어줘`, 주변 구두점 포함 문구는 final에서 1회 촬영한다.
- 유사하지만 다른 문장과 partial 결과는 촬영하지 않는다.
- 같은 final 이벤트를 연속 전달해도 캡처 요청은 1회다.
- `STREAMING`이 아니거나 TTS용 `SPEAKING` 잠금이 있으면 명령을 실행하지 않는다.
- 마이크 거부 시 수동 카메라 버튼은 계속 동작한다.
- recoverable 오류 재시작과 terminal 오류 중단을 각각 검증한다.

## 완료 기준

- Mock 스트리밍 중 partial/final 인식 문구가 UI에 표시된다.
- 한 번의 음성 명령이 TASK-01 경로를 통해 한 장만 촬영한다.
- 화면 이탈 후 `SpeechRecognizer`가 해제되고 백그라운드 재시작이 남지 않는다.

## 사용자 확인 절차

1. 앱에서 마이크 권한을 허용하고 Mock 스트리밍을 시작한다.
2. 일반 문장을 말해 문구만 표시되고 촬영되지 않는지 확인한다.
3. `사진 찍어줘`를 말해 한 장만 촬영되는지 확인한다.
4. 같은 문구를 빠르게 반복해 중복 촬영이 없는지 확인한다.
5. 마이크 권한을 거부한 뒤 음성 안내와 카메라 버튼의 정상 동작을 확인한다.
6. 스트림을 중지해 음성 인식도 중지되는지 확인한다.
