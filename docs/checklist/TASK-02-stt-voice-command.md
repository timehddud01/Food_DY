# TASK-02 체크리스트: STT 음성 명령

실행 문서: [TASK-02](../tasks/TASK-02-stt-voice-command.md)

## 권한/Controller

- [x] Manifest와 런타임 요청에 `RECORD_AUDIO`가 반영됐다.
- [x] 마이크 권한이 거부돼도 수동 카메라 버튼 기능은 유지된다.
- [x] `SpeechRecognizerController`가 메인 스레드에서 생성, 시작, 중지, 해제를 관리한다.
- [x] 기본 인식 언어가 `ko-KR`이다.

## 명령/상태

- [x] partial과 final 문구가 UI에 표시된다.
- [x] final `사진 찍어줘` 정확 일치만 공통 `requestCapture(VOICE)` 경로를 호출한다.
- [x] partial과 유사 문장은 촬영하지 않는다.
- [x] STT 세션 ID 기반 dedupe key로 중복 final을 막는다.
- [x] 스트림 상태와 화면 생명주기에 따라 STT를 시작하고 중지한다.
- [x] recoverable 오류와 terminal 오류를 구분한다.

## 검증

- [x] 정규화와 유사 문장 판별 unit test가 통과한다.
- [x] dedupe key unit test가 통과한다.
- [ ] 비스트리밍 상태 또는 TTS 차단 상태 테스트가 통과한다.
- [x] 권한 거부 시 음성 비활성화 경로가 코드에 반영되고 빌드 검증을 통과한다.
- [ ] 수동 테스트와 logcat 결과를 아래에 기록한다.

## 실행 증빙

- 실행 날짜/환경: 2026-07-14, Windows PowerShell, workspace `D:\KDY\Smartglasses\Food\FoodClient`
- 실행 명령과 결과:
  - `.\gradlew.bat assembleDebug` -> 성공
  - `.\gradlew.bat test` -> 성공
  - `.\gradlew.bat lint` -> 성공
- logcat 확인 결과: 이 세션에서는 미실행
- 미완료 항목/사유:
  - MockDeviceKit 기반 수동 음성 테스트와 실제 `adb logcat -s FoodVoice FoodCapture` 확인은 아직 수행하지 못했다.
  - TTS 차단 조건은 현재 앱에 TTS 상태가 없어서 별도 시나리오 검증을 하지 못했다.
