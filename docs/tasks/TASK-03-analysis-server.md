# TASK-03 로컬 음식 분석 서버 연동

## 목표

DAT 캡처에 성공한 이미지를 로컬 개발망의 분석 서버로 전송하고 음식명과 500자 이내 조리법을 표시한다. 캡처 성공과 분석 요청 실패를 독립된 결과로 유지하며, 원인별 logcat과 사용자 오류/재시도 처리를 제공한다.

선행 Task: TASK-01  
체크리스트: [TASK-03](../checklist/TASK-03-analysis-server.md)

## 선행 입력

서버 담당자와 다음 값을 먼저 확정한다. 값이 확정되지 않으면 fake 서버로 개발하되 실제 연동 완료로 체크하지 않는다.

- 개발 PC의 사설 IP와 포트
- `POST /v1/food/analyze`
- multipart 필드: `image`, `locale=ko-KR`, `maxRecipeChars=500`
- 성공 필드: `foodName`, `recipe`, `requestId`
- 음식이 아닌 이미지와 오류 응답의 상태 코드/본문 규칙

## 구현 지침

1. 네트워크 경계를 추가한다.
   - `analysis/AnalysisApi.kt`, `AnalysisModels.kt`, `FoodAnalysisRepository.kt`를 기본 구조로 사용한다.
   - HTTP, JSON, multipart 의존성은 한 계층에 모아 ViewModel 테스트에서 fake로 교체한다.
   - 연결/읽기 timeout, 취소, HTTP 오류, 파싱 오류를 구분한다.
2. 서버 주소를 안전하게 주입한다.
   - 오직 `local.properties`의 `ANALYZE_SERVER_URL`에서 debug `BuildConfig.ANALYSIS_BASE_URL`로 전달한다.
   - 저장소에 개인 IP나 비밀값을 고정하지 않는다.
   - debug 빌드에만 지정된 로컬 HTTP 호스트를 허용하고 release는 cleartext를 허용하지 않는다.
   - `INTERNET` 권한은 유지한다.
3. 이미지를 준비한다.
   - DAT `PhotoData.Bitmap`과 HEIC/EXIF 변환 결과를 공통 Bitmap으로 만든다.
   - 크기/품질 상한을 둔 JPEG로 변환해 메모리 사용과 업로드 시간을 제한한다.
   - 이미지 바이트, Base64, 파일 경로는 logcat에 남기지 않는다.
4. 응답을 검증한다.
   - `foodName`, `recipe`의 공백 아닌 필수값을 확인한다.
   - `recipe`가 Unicode 문자 기준 500자를 넘으면 계약 오류로 처리하거나 명시된 정책에 따라 안전하게 제한한다.
   - 요청 시작 시 클라이언트 correlation ID를 만들고, 성공 후 서버 `requestId`와 연결해 로그에 남긴다.
5. 상태와 오류를 분리한다.
   - DAT `capturePhoto().onSuccess` 직후 `capture_success`를 확정한 다음 분석 요청을 시작한다.
   - 서버 timeout/5xx/잘못된 JSON은 `analysis_failed`이며 `capture_failed`로 기록하지 않는다.
   - 분석 실패 후 보관된 최근 Bitmap으로 “다시 분석”할 수 있게 하고, 새 사진이 필요한 별도 동작과 구분한다.
   - 새 요청이나 화면 종료 시 이전 HTTP 호출을 취소한다.

## 오류 매핑

| 분류 | logcat 필드 예시 | 사용자 메시지/동작 |
|---|---|---|
| DAT 캡처 실패 | `FoodCapture capture_failed datError=...` | `사진을 촬영하지 못했습니다. 다시 촬영해 주세요.` |
| 연결/timeout | `FoodAnalysis analysis_failed category=network correlationId=...` | `사진은 촬영했지만 분석 서버에 연결하지 못했습니다. 서버 주소와 네트워크를 확인한 뒤 다시 분석해 주세요.` |
| HTTP 4xx | `category=http status=...` | 요청을 처리할 수 없다는 안내; 재촬영 필요 여부를 서버 계약에 맞춰 표시 |
| HTTP 5xx | `category=server status=...` | `서버가 사진을 분석하지 못했습니다. 잠시 후 다시 분석해 주세요.` |
| 잘못된 JSON/필수값 누락 | `category=invalid_response requestId=...` | `분석 결과 형식이 올바르지 않습니다.` |
| 음식 아님 | `category=not_food requestId=...` | `음식 사진을 확인하지 못했습니다. 다른 각도로 다시 촬영해 주세요.` |
| 500자 초과 | `category=contract_violation field=recipe` | 500자를 초과해 표시하지 않고 응답 오류 또는 명시된 제한 정책 적용 |

오류 로그에는 correlation ID, 서버 request ID, HTTP 상태, 오류 분류만 남기고 이미지와 인증 정보는 남기지 않는다.

## 테스트

MockWebServer 또는 동등한 fake 서버로 다음을 자동화한다.

- 정상 multipart 필드와 JPEG 전송, 정상 결과 표시
- timeout, 연결 실패, 4xx, 5xx
- 빈 `foodName`, 빈 `recipe`, 잘못된 JSON, 500자 초과
- 호출 취소와 늦게 도착한 이전 응답 무시
- 캡처 성공 후 분석 실패 시 캡처 성공 로그/상태 유지
- “다시 분석”에서 DAT 캡처를 다시 호출하지 않음
- 빌드 산출물과 코드/로그에 OpenAI API 키가 없음

## 완료 기준

- MockDeviceKit의 설정 이미지가 로컬 서버로 전송되고 음식명/조리법이 표시된다.
- 캡처 실패와 분석 실패가 상태, 로그 태그, 사용자 메시지에서 혼동되지 않는다.
- 모든 네트워크 오류에서 앱이 유지되고 사용자가 재시도할 수 있다.
- release 설정이 로컬 cleartext와 개발 주소를 허용하지 않는다.

## 사용자 확인 절차

1. 서버를 `0.0.0.0:<port>`에서 실행하고 휴대폰이 접근할 사설 IP를 확인한다.
2. `local.properties`에 `ANALYZE_SERVER_URL=http://<사설-IP>:<port>/`를 설정하고 앱을 빌드한다.
3. MockDeviceKit에 음식 이미지를 설정하고 카메라 버튼으로 촬영한다.
4. 화면이 `촬영 중 → 촬영 완료/분석 중 → 결과` 순서로 바뀌는지 확인한다.
5. 음식명과 조리법이 표시되고 조리법이 500자를 넘지 않는지 확인한다.
6. 서버를 중지한 뒤 다시 촬영해 “사진은 촬영했지만 분석 실패” 안내와 다시 분석 동작을 확인한다.
7. `adb logcat -s FoodCapture FoodAnalysis`로 캡처 성공과 분석 실패 로그가 별도 태그로 남는지 확인한다.
8. 서버를 다시 실행하고 재촬영 없이 “다시 분석”이 성공하는지 확인한다.
