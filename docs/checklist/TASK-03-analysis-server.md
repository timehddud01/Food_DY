# TASK-03 체크리스트 — 분석 서버 연동

실행 문서: [TASK-03](../tasks/TASK-03-analysis-server.md)

## 계약/설정

- [ ] 서버 IP, 포트, endpoint, 응답/오류 계약을 확정했다.
- [ ] debug `ANALYSIS_BASE_URL`이 외부 설정에서 주입된다.
- [ ] debug만 필요한 로컬 HTTP를 허용하고 release cleartext를 차단한다.
- [ ] 앱이 OpenAI API를 직접 호출하거나 키를 포함하지 않는다.

## 업로드/응답

- [ ] EXIF 반영 Bitmap을 크기 제한 JPEG로 변환한다.
- [ ] multipart의 image/locale/maxRecipeChars를 전송한다.
- [ ] timeout, HTTP, 파싱, 음식 아님, 계약 오류가 구분된다.
- [ ] `foodName`/`recipe` 필수값과 recipe 500자 제한을 검증한다.
- [ ] 화면 종료/새 요청에서 이전 호출을 취소한다.

## 캡처/분석 분리

- [ ] DAT `onSuccess` 후 캡처 성공을 확정하고 분석을 시작한다.
- [ ] 서버 실패가 캡처 실패 상태나 로그로 기록되지 않는다.
- [ ] `FoodCapture`와 `FoodAnalysis` 태그로 logcat을 구분할 수 있다.
- [ ] 분석 실패 메시지가 “사진은 촬영했지만”으로 원인을 분명히 한다.
- [ ] 최근 Bitmap으로 재촬영 없이 분석을 재시도할 수 있다.

## 검증

- [ ] 정상 multipart/응답 테스트가 통과한다.
- [ ] timeout/연결 실패/4xx/5xx 테스트가 통과한다.
- [ ] 잘못된 JSON/빈 필드/500자 초과 테스트가 통과한다.
- [ ] 취소와 이전 응답 무시 테스트가 통과한다.
- [ ] 캡처 성공 후 분석 실패 분리 테스트가 통과한다.
- [ ] MockDeviceKit 설정 이미지의 로컬 서버 연동이 성공한다.
- [ ] 소스/산출물/로그 보안 점검 결과를 기록했다.

## 실행 증빙

- 실행 날짜/환경:
- 서버 주소(비밀값 제외):
- 실행 명령과 결과:
- `FoodCapture`/`FoodAnalysis` logcat 핵심 결과:
- 미완료 항목/사유:
