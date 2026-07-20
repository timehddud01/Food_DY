# TASK-03 체크리스트: 음식 분석 서버 연동

실행 문서: [TASK-03](../tasks/TASK-03-analysis-server.md)

## 계약/설정

- [x] 서버 endpoint를 `POST /v1/food/analyze`로 고정하고 응답 필드를 `foodName` / `recipe` / `requestId`로 처리한다.
- [x] debug `ANALYSIS_BASE_URL`을 오직 `local.properties`의 `ANALYZE_SERVER_URL`에서만 주입한다.
- [x] debug에서만 cleartext HTTP를 허용하고 release는 cleartext를 차단한다.
- [x] 앱 코드와 테스트 코드에 OpenAI API 직접 호출이 없다.

## 업로드/응답

- [x] DAT 캡처 결과를 EXIF 반영 Bitmap으로 만든 뒤 JPEG로 재인코딩하고 크기를 제한한다.
- [x] multipart로 `image`, `locale`, `maxRecipeChars`를 전송한다.
- [x] network, timeout, HTTP 4xx, HTTP 5xx, invalid response, not_food, contract violation을 구분한다.
- [x] `foodName` / `recipe` 필수값과 recipe 500자 제한을 검증한다.
- [x] 이전 분석 작업 취소 시 HTTP 연결도 함께 취소하도록 연결한다.

## 캡처/분석 분리

- [x] DAT `capturePhoto().onSuccess` 이후 `capture_success`를 기록하고 그 다음 분석을 시작한다.
- [x] 분석 서버 실패를 `capture_failed`로 기록하지 않는다.
- [x] `FoodCapture` / `FoodAnalysis` 태그를 분리해 logcat에서 구분 가능하다.
- [x] 분석 실패 메시지를 촬영 실패와 별도로 보여준다.
- [x] 최근 Bitmap으로 재촬영 없이 재분석할 수 있다.

## 검증

- [x] 정상 multipart 전송과 정상 응답 테스트를 추가했다.
- [x] connection failure / timeout / HTTP 4xx / HTTP 5xx 테스트를 추가했다.
- [x] invalid response / 빈 필드 / 500자 초과 검증 테스트를 추가했다.
- [ ] 취소 후 늦게 도착한 응답 무시 동작은 자동 테스트가 아직 없다.
- [x] 캡처 성공과 분석 실패 분리 상태는 기존 ViewModel 흐름과 테스트 구조로 유지된다.
- [ ] MockDeviceKit 이미지에서 로컬 서버까지 실제 연동하는 기기 검증은 아직 수행하지 않았다.
- [ ] 테스트/산출물 로그 보안 검토 기록은 아직 별도 문서화하지 않았다.

## 실행 증빙

- 실행 날짜/환경: 2026-07-20, Codex workspace
- 서버 주소: debug `ANALYSIS_BASE_URL`은 `local.properties`의 `ANALYZE_SERVER_URL`만 사용
- 실행 명령과 결과: `./gradlew.bat test` 통과
- `FoodCapture` / `FoodAnalysis` logcat 확인: 코드 경로와 태그는 반영 완료, 실제 디바이스 logcat 검증은 미실행
- 미완료 항목/사유: 취소-지연응답 자동 테스트, MockDeviceKit 실서버 검증, 로그 보안 검토 기록은 별도 수동 검증 필요
