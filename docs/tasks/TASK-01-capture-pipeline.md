# TASK-01 공통 촬영 파이프라인과 상태 경계

## 목표

기존 버튼 촬영 동작을 보존하면서 버튼과 향후 음성 명령이 같은 촬영 진입점을 사용하도록 만든다. DAT 캡처 성공/실패와 후속 분석 성공/실패를 서로 다른 상태와 오류로 다룰 수 있는 최소 경계를 만든다.

체크리스트: [TASK-01](../checklist/TASK-01-capture-pipeline.md)

## 범위

- 기능 추가 전 `assembleDebug`, 단위 테스트, 기존 MockDeviceKit 테스트 조건 기록
- `CaptureTrigger.BUTTON`, `CaptureTrigger.VOICE` 정의
- `StreamViewModel.requestCapture(trigger)` 단일 진입점 추가
- `STREAMING`, `isCapturing`, `isAnalyzing` 기반 중복 요청 차단
- 캡처 결과를 후속 분석 계층으로 전달할 수 있는 인터페이스와 UI 상태 정의
- 캡처/분석 작업 취소 및 화면 이탈 정책 정의

STT 프레임워크 구현, 실제 HTTP 호출, TTS 구현은 이 Task에 포함하지 않는다.

## 구현 지침

1. 현재 기준선을 먼저 확인한다.
   - MockDeviceKit을 enable하고 Ray-Ban Meta를 pair한 뒤 Power On → Unfold → Don 순서로 준비한다.
   - `setCameraFeed()`와 `setCapturedImage()`를 설정해 스트리밍과 기존 버튼 촬영을 확인한다.
   - 실패한 기존 테스트가 있다면 기능 변경과 구분할 수 있도록 체크리스트에 기록한다.
2. 촬영 진입점을 통합한다.
   - `capturePhoto()` 직접 호출은 `requestCapture(CaptureTrigger.BUTTON)`로 대체한다.
   - 향후 음성 명령도 같은 메서드를 사용하게 공개 경계를 만든다.
   - 조건 검사는 한 번의 상태 갱신 흐름에서 수행해 빠른 연속 입력이 2회 촬영으로 이어지지 않게 한다.
3. 캡처와 분석 상태를 분리한다.
   - 캡처 시작은 `CAPTURING`, DAT `onSuccess`는 캡처 성공으로 확정한 뒤에만 `ANALYZING`으로 전환한다.
   - DAT `onFailure`는 캡처 오류이고, 캡처 성공 뒤 repository 실패는 분석 오류이다.
   - 분석 오류가 발생해도 캡처 자체를 실패로 되돌리거나 “사진 촬영 실패”로 표시하지 않는다.
   - 최근 성공 Bitmap을 보관할 수 있게 하여 분석 재시도가 불필요한 재촬영을 요구하지 않게 한다.
4. 프레임워크와 네트워크 경계를 인터페이스로 감싼다.
   - ViewModel 테스트에서 fake 분석기와 fake 음성/TTS 컨트롤러를 주입할 수 있어야 한다.
   - Android 프레임워크 객체를 ViewModel 내부에 직접 확산시키지 않는다.
5. 종료를 처리한다.
   - 스트림 `STOPPED`/`CLOSED`, 세션 terminal stop, 화면 이탈, `onCleared()`에서 진행 중 캡처 후속 작업과 분석 Job을 취소한다.
   - terminal stop 이후 기존 세션을 재사용하지 않는다.

## 로그와 사용자 메시지

다음과 같이 원인별 태그와 메시지를 분리한다. 문구는 리소스로 관리해도 된다.

| 상황 | logcat 예시 | 사용자 메시지 예시 |
|---|---|---|
| 스트리밍 전 촬영 | `W/FoodCapture capture_rejected state=...` | `스트리밍이 시작된 뒤 촬영해 주세요.` |
| 중복 요청 | `D/FoodCapture capture_ignored reason=busy` | 별도 팝업 없이 현재 진행 상태 유지 |
| DAT 캡처 실패 | `E/FoodCapture capture_failed error=...` | `사진을 촬영하지 못했습니다. 글래스 연결 상태를 확인하고 다시 시도해 주세요.` |
| DAT 캡처 성공 | `D/FoodCapture capture_success trigger=...` | `사진 촬영 완료. 음식을 분석하고 있습니다.` |
| 후속 분석 실패 | `E/FoodAnalysis analysis_failed category=...` | `사진은 촬영했지만 분석하지 못했습니다. 다시 분석해 주세요.` |

typed DAT 오류의 `description`은 logcat 진단용으로 남기고, 사용자에게는 현지화되고 조치 가능한 문구를 보여준다.

## 테스트

- `STREAMING`이 아닐 때 DAT 캡처가 호출되지 않는다.
- 버튼 요청과 음성 요청이 같은 캡처 함수와 동일 상태 전이를 사용한다.
- 빠른 연속 요청과 같은 음성 final 중복 이벤트에서 캡처가 1회만 실행된다.
- DAT 캡처 실패는 분석기를 호출하지 않고 캡처 오류로 표시된다.
- DAT 캡처 성공 뒤 fake 분석 실패는 캡처 성공을 유지하고 분석 오류로 표시된다.
- 화면 이탈과 terminal stop에서 진행 중 Job이 취소된다.

## 완료 기준

- 기존 버튼 촬영이 동작하고 `requestCapture(BUTTON)` 외의 UI 직접 캡처 경로가 없다.
- 캡처 성공과 분석 요청 실패가 상태, 로그, 사용자 메시지에서 명확히 구분된다.
- 단위 테스트와 기존 회귀 테스트 결과가 체크리스트에 기록된다.

## 사용자 확인 절차

1. MockDeviceKit에서 글래스를 준비하고 스트리밍을 시작한다.
2. 카메라 버튼을 한 번 눌러 캡처 완료 상태를 확인한다.
3. 카메라 버튼을 빠르게 여러 번 눌러 사진이 한 장만 처리되는지 확인한다.
4. 스트리밍을 중지한 뒤 버튼을 눌러 안내 메시지가 표시되는지 확인한다.
5. fake 분석 실패 조건에서 “촬영 실패”가 아니라 “촬영 완료 후 분석 실패”로 표시되는지 확인한다.
