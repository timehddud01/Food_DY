# TASK-05 체크리스트 — Mock/실기기 검증

실행 문서: [TASK-05](../tasks/TASK-05-validation.md)

## 자동 검증

- [ ] STT 정규화/중복/오류 단위 테스트가 통과한다.
- [ ] 캡처와 분석 성공/실패 조합 테스트가 통과한다.
- [ ] 서버 정상/timeout/HTTP/JSON/500자 테스트가 통과한다.
- [ ] TTS 중지/재개와 명령 차단 테스트가 통과한다.
- [ ] `assembleDebug`, `test`, `lint` 결과를 기록했다.

## MockDeviceKit

- [ ] enable/pair/Power On/Unfold/Don 순서로 준비했다.
- [ ] `setCameraFeed()`와 `setCapturedImage()`를 설정했다.
- [ ] 버튼과 음성 명령의 동일 파이프라인을 확인했다.
- [ ] 서버 오류에서 캡처 성공/분석 실패 분리를 확인했다.
- [ ] fold/doff/power-off 취소와 복구를 확인했다.
- [ ] 테스트 종료 후 MockDeviceKit을 disable했다.

## 실제 스마트글래스

- [ ] DAT 0.8.0, Meta AI 앱, 펌웨어 호환성을 확인했다.
- [ ] Developer Mode/자격 증명과 앱 등록 상태를 확인했다.
- [ ] Bluetooth와 DAT 카메라 권한을 확인했다.
- [ ] 세션과 스트림 상태 전이를 logcat에서 확인했다.
- [ ] 음성/버튼 종단간 결과와 TTS/STT 재개를 확인했다.
- [ ] 주변 소음, fold/doff, Bluetooth 단절, 서버 timeout을 확인했다.

## 오류/보안

- [ ] typed DAT 오류가 logcat과 사용자 UI에 노출된다.
- [ ] 캡처 성공과 분석 실패가 별도 태그/메시지로 확인된다.
- [ ] OpenAI API 키, 이미지 본문, 민감 정보가 앱/로그에 없다.

## 실행 증빙

- 실행 날짜/휴대폰/Android 버전:
- Meta AI 앱/글래스 펌웨어:
- 실행 명령과 결과:
- MockDeviceKit 결과:
- 실제 글래스 결과:
- logcat 핵심 결과:
- 생략/미완료 항목과 재실행 조건:
