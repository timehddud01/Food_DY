# TASK-04 체크리스트 — TTS/STT 조율

실행 문서: [TASK-04](../tasks/TASK-04-tts-orchestration.md)

## TTS

- [ ] `TextToSpeechController`가 초기화/언어/speak/stop/shutdown을 감싼다.
- [ ] `ko-KR` 지원 여부와 초기화 오류를 처리한다.
- [ ] 음식명과 조리법을 고유 utterance ID로 읽는다.
- [ ] TTS 실패에도 분석 텍스트 결과를 유지한다.

## STT 상호 배제/생명주기

- [ ] TTS 직전 STT와 예약된 자동 재시작을 중지한다.
- [ ] `SPEAKING` 중 STT 명령이 촬영을 유발하지 않는다.
- [ ] TTS 완료 후 `STREAMING`일 때만 STT를 재개한다.
- [ ] 스트림 중지 후 STT가 재개되지 않는다.
- [ ] fold/doff/화면 이탈/`onCleared()`에서 자원을 정리한다.

## 검증

- [ ] fake TTS로 STT 중지/재개 테스트가 통과한다.
- [ ] `SPEAKING` 명령 차단 테스트가 통과한다.
- [ ] TTS 완료 전 스트림 중지 테스트가 통과한다.
- [ ] TTS 미지원/오류 시 결과 UI 유지 테스트가 통과한다.
- [ ] 사용자 수동 테스트와 logcat 결과를 기록했다.

## 실행 증빙

- 실행 날짜/환경:
- 실행 명령과 결과:
- logcat 핵심 결과:
- 미완료 항목/사유:
