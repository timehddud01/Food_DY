# FoodClient Task 실행 순서

`docs/PLAN.md`를 구현 가능한 5개 Task로 정리했다. 한 번에 하나의 Task만 실행하고, 완료 시 같은 번호의 `docs/checklist` 문서에 실행 결과와 증빙을 기록한다.

| 순서 | Task | 목적 | 선행 Task |
|---|---|---|---|
| 1 | [TASK-01 공통 촬영 파이프라인](TASK-01-capture-pipeline.md) | 버튼/음성의 단일 촬영 진입점과 테스트 가능한 상태 경계 구성 | 없음 |
| 2 | [TASK-02 STT 음성 명령](TASK-02-stt-voice-command.md) | 한국어 연속 인식과 1회 촬영 명령 연결 | TASK-01 |
| 3 | [TASK-03 분석 서버 연동](TASK-03-analysis-server.md) | 촬영 이미지를 로컬 서버로 보내고 결과/오류 표시 | TASK-01 |
| 4 | [TASK-04 TTS와 생명주기 조율](TASK-04-tts-orchestration.md) | 결과 낭독과 STT 상호 배제, 자원 정리 | TASK-02, TASK-03 |
| 5 | [TASK-05 Mock/실기기 검증](TASK-05-validation.md) | 자동 테스트와 실제 스마트글래스 종단간 검증 | TASK-01~04 |

## 공통 실행 원칙

- 기존 DAT 등록, 권한, `DeviceSession`, `Stream` 상태 흐름을 유지한다.
- 사용자 경로에서 `DatResult.getOrThrow()`를 새로 사용하지 않고 typed failure를 로그와 UI에 전달한다.
- 세션 상태와 스트림 상태를 별도로 관찰하며, `capturePhoto()`는 `StreamState.STREAMING`일 때만 호출한다.
- 앱에 OpenAI API 키를 저장하거나 OpenAI API를 직접 호출하지 않는다.
- 사진 본문, 음성 원문 등 민감 데이터는 logcat에 남기지 않는다.
- Task 범위 밖의 리팩터링은 다음 Task로 넘긴다.

## 공통 검증 명령

Windows PowerShell에서는 다음 명령을 기준으로 사용한다.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat test
.\gradlew.bat lint
```

연결된 에뮬레이터나 기기가 있을 때만 관련 계측 테스트를 실행한다.

```powershell
.\gradlew.bat connectedAndroidTest
```
