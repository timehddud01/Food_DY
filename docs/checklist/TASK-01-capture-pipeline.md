# TASK-01 체크리스트: 공통 캡처 파이프라인
실행 문서: [TASK-01](../tasks/TASK-01-capture-pipeline.md)

## 기본 확인

- [x] `assembleDebug` 결과와 실행 날짜를 기록한다.
- [x] 기존 단위/정적 검증 결과 또는 실행 불가 사유를 기록한다.
- [ ] MockDeviceKit 스트리밍과 기존 버튼 캡처를 실제로 확인한다.

## 구현

- [x] `CaptureTrigger.BUTTON`와 `VOICE`가 정의된다.
- [x] 버튼은 공통 `requestCapture(BUTTON)`만 호출한다.
- [x] `STREAMING`, 캡처 중, 분석 중 조건으로 중복 요청을 막는다.
- [x] DAT 캡처 성공과 후속 분석 실패가 별도 상태로 분리된다.
- [x] 캡처 성공 Bitmap으로 분석만 다시 시도할 수 있는 구조가 있다.
- [x] 종료 시 캡처 후속 작업과 분석 Job을 취소한다.

## 로그/UI

- [x] `FoodCapture`와 `FoodAnalysis` 로그가 분리된다.
- [x] typed DAT 오류가 logcat에 기록되도록 구현된다.
- [x] 캡처 실패와 분석 실패의 사용자 메시지가 다르다.
- [x] 이미지 본문이나 민감 데이터가 로그에 남지 않는다.

## 검증

- [x] 비스트리밍 상태 캡처 거부 테스트가 통과한다.
- [x] 중복 입력 1회 처리 테스트가 통과한다.
- [ ] 캡처 실패 후 분석 미호출 테스트가 통과한다.
- [ ] 캡처 성공 후 분석 실패 분리 테스트가 통과한다.
- [x] `test`, `lint`, `assembleDebug` 결과를 아래에 기록한다.

## 실행 증적

- 실행 날짜/환경: 2026-07-14, Windows PowerShell, Codex workspace `D:\KDY\Smartglasses\Food\FoodClient`
- 실행 명령과 결과:
  - `.\gradlew.bat testDebugUnitTest` 성공
  - `.\gradlew.bat assembleDebug` 성공
  - `.\gradlew.bat lint` 성공
- logcat 점검 결과: 코드상 `FoodCapture` / `FoodAnalysis` 태그 분리 적용, DAT 오류는 `error.description`만 기록
- 미완료 항목/사유:
  - MockDeviceKit 실기/계측 검증은 이번 턴에서 실행하지 않음
  - 캡처 실패 후 분석 미호출, 캡처 성공 후 분석 실패 분리 시나리오는 계측 또는 ViewModel 주입형 추가 테스트가 더 필요함
