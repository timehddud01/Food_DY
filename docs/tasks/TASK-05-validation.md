# TASK-05 MockDeviceKit 자동 검증과 실제 글래스 확장

## 목표

TASK-01~04의 정상/실패 흐름을 MockDeviceKit과 fake 구성요소로 반복 검증한 뒤, 앱 계층을 바꾸지 않고 실제 Meta 스마트글래스 종단간 테스트를 수행한다.

선행 Task: TASK-01~04  
체크리스트: [TASK-05](../checklist/TASK-05-validation.md)

## 범위

- ViewModel/정규화/repository JVM 단위 테스트
- MockWebServer 또는 fake 서버 테스트
- MockDeviceKit 계측 및 Compose UI 테스트
- 실제 글래스 등록, 권한, 스트리밍, 분석, TTS 검증
- logcat과 사용자 오류 메시지 증빙 기록

## 구현 지침

1. 자동 테스트를 완성한다.
   - fake STT로 partial/final, 정규화, 중복 final, 연속 오류를 검증한다.
   - fake DAT 캡처와 fake 분석기로 캡처 성공/실패와 분석 성공/실패 조합을 검증한다.
   - fake TTS로 STT 중지/재개와 `SPEAKING` 명령 차단을 검증한다.
   - fake 서버로 정상, timeout, HTTP 오류, 잘못된 JSON, 500자 초과를 검증한다.
2. MockDeviceKit 계측 테스트를 추가한다.
   - `enable()` 후 Ray-Ban Meta를 pair하고 Power On → Unfold → Don 순서로 상태를 만든다.
   - `setCameraFeed()`에 H.264/H.265 영상, `setCapturedImage()`에 JPEG/PNG를 설정한다.
   - 화면 버튼과 음성 명령이 같은 이미지와 상태 결과를 만드는지 확인한다.
   - fold/doff/power-off 중 요청 취소와 UI 복구를 확인한다.
   - 테스트 종료 후 MockDeviceKit을 disable한다.
3. 검증 명령을 기록한다.
   - `assembleDebug`, `test`, `lint`, 가능한 계측 테스트의 명령, 날짜, 결과를 체크리스트에 남긴다.
   - 환경 문제로 생략한 테스트는 통과로 표시하지 않고 이유와 재실행 조건을 적는다.
4. 실제 글래스로 확장한다.
   - Meta AI 앱/펌웨어와 DAT 0.8.0 호환성을 확인한다.
   - 개발 빌드의 Developer Mode와 자격 증명, 앱 등록, Bluetooth, DAT 카메라 권한을 순서대로 확인한다.
   - `Wearables.registrationState`, `Wearables.devices`, `DeviceSessionState`, `StreamState` 전이를 logcat으로 확인한다.
   - terminal stop 세션을 재사용하지 않고 필요 시 새 세션을 만든다.

## 필수 시나리오

| 영역 | 시나리오 | 기대 결과 |
|---|---|---|
| 음성 | `사진 찍어줘` final | 문구 표시, 사진/분석 각 1회 |
| 버튼 | 카메라 버튼 | 음성과 동일 파이프라인 |
| 캡처 | DAT typed failure | `FoodCapture` 실패 로그와 촬영 오류 안내, 서버 미호출 |
| 분석 | 캡처 성공 후 timeout/5xx | `capture_success` 유지, `FoodAnalysis` 실패 로그와 다시 분석 |
| 응답 | 잘못된/500자 초과 결과 | 계약 오류, 500자 초과 미표시 |
| TTS | 낭독 중 명령 | STT 중지, 추가 촬영 없음 |
| 생명주기 | fold/doff/연결 끊김 | 호출 취소, 자원 정리, 조치 가능한 안내 |
| 권한 | 마이크 거부 | 음성만 비활성, 버튼 촬영 유지 |
| 보안 | 소스/산출물/로그 점검 | OpenAI API 키와 이미지 본문 없음 |

## logcat 진단 순서

1. SDK 초기화가 등록/세션 API보다 먼저 실행됐는지 확인한다.
2. 등록 완료와 `Wearables.devices`의 연결 가능 기기를 확인한다.
3. Developer Mode, Bluetooth, DAT 카메라 권한을 확인한다.
4. `DeviceSessionState.STARTED` 뒤 Stream capability가 추가되고 `StreamState.STREAMING`이 되는지 확인한다.
5. `FoodCapture`와 `FoodAnalysis` 로그를 분리해 캡처 성공 여부와 서버 요청 실패 여부를 판별한다.
6. typed `DeviceSessionError`, `StreamError`, 캡처 오류 설명과 사용자 현지화 메시지가 함께 제공되는지 확인한다.

## 완료 기준

- 실제 글래스 없이 핵심 정상/실패 자동 테스트가 반복 통과한다.
- 실제 글래스에서 음성/버튼 촬영 → 서버 분석 → UI/TTS → STT 재개의 종단간 흐름이 성공한다.
- Mock/실기기 전환을 위해 ViewModel/Repository/UI 분기를 추가하지 않는다.
- 모든 필수 시나리오와 검증 명령의 결과가 체크리스트에 기록된다.

## 사용자 확인 절차

### MockDeviceKit

1. 로컬 분석 서버와 debug 서버 주소를 준비한다.
2. 앱을 설치하고 Bluetooth, 카메라, 마이크 권한을 설정한다.
3. MockDeviceKit을 enable하고 Ray-Ban Meta를 pair한다.
4. Power On → Unfold → Don 후 영상과 촬영 이미지를 지정한다.
5. 스트리밍 중 음성 명령과 카메라 버튼을 각각 실행한다.
6. 캡처 성공, 분석 중, 결과 표시, TTS, STT 재개의 순서를 확인한다.
7. 서버 중지, 잘못된 응답, 마이크 거부, fold/doff를 차례로 시험한다.

### 실제 스마트글래스

1. DAT 0.8.0 호환 Meta AI 앱/펌웨어와 Developer Mode를 확인한다.
2. 앱 등록과 DAT 카메라 권한을 완료하고 연결 기기를 확인한다.
3. 휴대폰과 개발 PC가 같은 로컬 네트워크에서 통신하는지 확인한다.
4. 글래스를 착용하고 스트리밍을 시작한다.
5. 음성 명령과 버튼으로 실제 음식을 각각 촬영해 결과/TTS를 확인한다.
6. 주변 소음, TTS 중 재발화, fold/doff, Bluetooth 단절, 서버 timeout을 시험한다.
7. logcat에서 캡처 성공과 분석 실패가 분리되고 각 오류에 사용자 조치 문구가 있는지 확인한다.
