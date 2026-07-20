# TASK-04 체크리스트: TTS/STT 오케스트레이션

실행 문서: [TASK-04](../tasks/TASK-04-tts-orchestration.md)

## TTS

- [x] `TextToSpeechController`가 초기화, 언어 확인, `speak/stop/shutdown`을 감싼다.
- [x] `ko-KR` 지원 여부와 초기화 오류를 처리한다.
- [x] 고유 utterance ID로 진행 상태를 추적한다.
- [x] TTS 실패여도 분석 텍스트 결과를 유지한다.

## STT 상호 배제/수명주기

- [x] TTS 직전 STT와 예약된 자동 재시작을 중단한다.
- [x] `SPEAKING` 중 STT 명령으로 촬영이 재진입하지 않는다.
- [x] TTS 완료 후 `STREAMING`일 때만 STT 재개를 시도한다.
- [x] 스트림 중단 후에는 STT를 재개하지 않는다.
- [x] fold/doff/화면 이탈/`onCleared()`에 대응하는 정리 경로에 STT/TTS 중단이 포함된다.

## 검증

- [x] 상태머신 단위 테스트로 STT 중단/재개 조건을 검증했다.
- [x] fake TTS 기반 안드로이드 테스트 소스를 추가했다.
- [x] `SPEAKING` 명령 차단 테스트를 추가했다.
- [x] TTS 완료 후 스트림 중단 시 재개 금지 테스트를 추가했다.
- [x] TTS 미지원/오류 시 텍스트 결과 유지 경로를 코드로 분리했다.
- [ ] 사용자 수동 테스트와 logcat 순서 확인은 아직 남아 있다.

## 실행 증빙

- 실행 일시/환경:
  - 2026-07-20
  - Windows / PowerShell / `D:\KDY\Smartglasses\Food\FoodClient`
- 실행 명령과 결과:
  - `.\gradlew testDebugUnitTest` : 성공
  - `.\gradlew compileDebugAndroidTestKotlin` : 성공
- logcat 전달 결과:
  - 자동 검증 미실행
- 미완료 항목/사유:
  - 실제 기기 또는 MockDeviceKit 화면 상호작용 기반 수동 테스트는 이 세션에서 수행하지 않음
