# FoodClient 개발 계획

## 1. 목표

Meta Wearables DAT SDK 0.8.0의 CameraAccess 샘플을 기반으로 다음 사용자 흐름을 구현한다.

1. 사용자가 스트리밍을 시작한다.
2. 앱은 스트리밍 중 계속 음성을 듣고 인식 문구를 스마트폰 UI에 표시한다.
3. `사진 찍어줘` 또는 공백을 제거한 동일 문구가 인식되면 카메라 버튼을 누른 것과 같은 `capturePhoto()` 경로로 사진을 한 번 촬영한다.
4. 앱은 촬영 이미지를 OpenAI API로 직접 보내지 않고 로컬 개발망의 분석 서버로 전송한다.
5. 분석 서버가 반환한 음식명과 500자 이내 조리법을 스마트폰 UI에 표시한다.
6. 앱은 결과를 TTS로 읽으며, TTS 재생 중에는 STT를 멈추고 재생 완료 후 자동으로 다시 듣는다.

초기 개발과 자동 검증은 MockDeviceKit으로 수행하고, 같은 앱 계층과 상태 흐름을 유지한 채 실제 Meta 스마트글래스 검증으로 확장한다.

## 2. 현재 기준선

- SDK 버전은 `mwdat = "0.8.0"`이고 `mwdat-core`, `mwdat-camera`, `mwdat-mockdevice`가 연결되어 있다.
- `MainActivity`가 Android 권한 승인 후 `Wearables.initialize(this)`를 호출한다.
- `WearablesViewModel`이 등록, 디바이스 선택, DAT 카메라 권한을 관리한다.
- `StreamViewModel`이 `DeviceSession`과 `Stream`을 만들고 `StateFlow`로 스트림 상태를 노출한다.
- `StreamViewModel.capturePhoto()`는 `StreamState.STREAMING`일 때만 DAT `capturePhoto()`를 호출하며 중복 촬영을 막는다.
- `MockDeviceKitViewModel`에서 모의 글래스 페어링, 전원/착용 상태, 영상 피드, 촬영 이미지를 설정할 수 있다.
- 현재 STT, TTS, 분석 서버 클라이언트, 음식 분석 결과 상태는 없다.

기존 DAT 생명주기와 `DatResult`의 typed failure 처리를 유지하고, 음성 버튼과 화면 버튼은 반드시 하나의 촬영 진입점으로 합친다.

## 3. 범위

### 포함

- Android `SpeechRecognizer` 기반 한국어 STT
- 인식 중/최종 문구 및 오류 상태 UI
- 음성 명령과 화면 버튼이 공유하는 촬영 동작
- 로컬 사설 IP의 `http://` 분석 서버 통신
- 촬영 이미지 업로드와 음식명/조리법 응답 처리
- 결과 UI와 Android `TextToSpeech` 기반 한국어 TTS
- TTS 중 STT 일시 중지 및 종료 후 자동 재개
- MockDeviceKit 우선 테스트와 실제 글래스 후속 테스트
- 권한, 네트워크, 서버 오류 및 생명주기 복구

### 제외

- Android 앱에서 OpenAI API 직접 호출 또는 API 키 저장
- 분석 서버의 OpenAI 프롬프트/모델 구현 세부사항
- 사용자 계정, 분석 이력 영구 저장, 배포용 서버 운영
- 이번 단계에서 Display Access 모듈을 이용한 글래스 디스플레이 UI

## 4. 목표 구조

```text
StreamScreen
  ├─ StreamViewModel ── DAT Session/Stream ── Mock 또는 실제 글래스
  └─ VoiceInteractionViewModel
       ├─ SpeechRecognizerController
       ├─ FoodAnalysisRepository ── AnalysisApi ── 로컬 HTTP 분석 서버 ── OpenAI API
       └─ TextToSpeechController
```

권장 패키지 구조는 다음과 같다.

```text
cameraaccess/
├─ analysis/
│  ├─ AnalysisApi.kt
│  ├─ AnalysisModels.kt
│  └─ FoodAnalysisRepository.kt
├─ voice/
│  ├─ SpeechRecognizerController.kt
│  ├─ TextToSpeechController.kt
│  ├─ VoiceInteractionUiState.kt
│  └─ VoiceInteractionViewModel.kt
├─ stream/
│  ├─ StreamUiState.kt
│  └─ StreamViewModel.kt
└─ ui/
   └─ StreamScreen.kt
```

Android 프레임워크 객체는 controller에서 감싸고, ViewModel은 콜백을 `StateFlow` 상태와 단발성 동작으로 변환한다. 네트워크 계층은 인터페이스로 분리하여 JVM 단위 테스트에서 fake 구현으로 교체할 수 있게 한다.

## 5. 핵심 설계

### 5.1 단일 촬영 진입점

- `StreamViewModel.requestCapture(trigger)`를 만들고 `VOICE`, `BUTTON` 트리거를 받는다.
- 화면 버튼과 `사진 찍어줘` 명령 모두 이 메서드만 호출한다.
- `StreamState.STREAMING`, `isCapturing == false`, `isAnalyzing == false` 조건을 원자적으로 확인해 중복 요청을 차단한다.
- 명령 정규화는 공백과 구두점을 제거한 후 `사진찍어줘`와 정확히 일치시키는 방식으로 시작한다. 부분 인식 결과에서는 UI만 갱신하고 촬영은 최종 인식 결과에서만 실행한다.
- 동일 최종 문구가 여러 번 전달되는 경우를 막기 위해 촬영 시작부터 완료/실패까지 명령을 잠그고, STT 세션 ID 또는 짧은 디바운스를 함께 둔다.
- DAT `capturePhoto()`의 `onSuccess`에서 얻은 `PhotoData.Bitmap` 또는 HEIC 변환 결과를 공통 `Bitmap`으로 만든 뒤 분석 파이프라인으로 전달한다.
- `onFailure { error, _ -> ... }`에서 typed 오류 설명을 로그와 UI에 반영하며 `getOrThrow()`를 새 사용자 경로에 사용하지 않는다.

### 5.2 STT 연속 듣기

- Android `SpeechRecognizer`와 `RecognizerIntent`를 사용하고 기본 언어를 `ko-KR`로 설정한다.
- `RECORD_AUDIO` 권한을 Manifest와 런타임 권한 요청에 추가한다. 사용자가 거부하면 스트리밍/카메라는 유지하되 음성 명령만 비활성화하고 안내를 표시한다.
- 스트림이 `STREAMING`에 도달하면 듣기를 시작하고 `PAUSED`, `STOPPED`, `CLOSED` 또는 화면 이탈 시 중지한다.
- `onPartialResults`와 `onResults`의 최신 문구를 `recognizedText`에 저장해 화면에 표시한다.
- 일반적인 음성 인식 종료(`NO_MATCH`, `SPEECH_TIMEOUT`) 뒤에는 짧은 지연 후 다시 시작한다. 권한 오류, 클라이언트 오류, 연속 오류는 무한 재시작하지 않고 사용자 재시도 상태로 전환한다.
- `SpeechRecognizer` 생성/호출/해제는 메인 스레드에서 수행하고 Activity/화면 생명주기에 맞춰 `destroy()`한다.

### 5.3 분석 서버 계약

앱은 OpenAI 자격 증명을 포함하지 않는다. 분석 서버만 OpenAI API를 호출한다.

개발용 계약 초안:

```http
POST /v1/food/analyze
Content-Type: multipart/form-data

image: food.jpg (image/jpeg)
locale: ko-KR
maxRecipeChars: 500
```

```json
{
  "foodName": "김치볶음밥",
  "recipe": "500자 이내의 조리법",
  "requestId": "server-generated-id"
}
```

- `foodName`과 `recipe`를 필수값으로 검증하고, recipe는 Unicode 문자 기준 500자를 초과하면 응답 오류로 처리하거나 UI 표시 전에 안전하게 제한한다. 서버도 동일 제약을 강제한다.
- 촬영 Bitmap은 EXIF 변환 후 JPEG로 압축하고 이미지 크기/품질 상한을 정해 메모리와 업로드 시간을 제한한다.
- 연결/읽기 timeout, HTTP 상태 코드, 잘못된 JSON, 음식 아님, 서버 오류를 구분한 sealed error로 UI에 전달한다.
- 요청마다 `requestId`를 로그에 남기되 이미지 본문과 민감 데이터는 로그에 남기지 않는다.
- ViewModel이 정리되거나 새 요청으로 대체되면 진행 중 호출을 취소한다.

서버 주소는 소스에 고정하지 않고 `local.properties` 또는 Gradle 속성에서 debug `BuildConfig.ANALYSIS_BASE_URL`로 주입한다. 예시는 `http://192.168.0.10:8080/`이며 실제 개발 PC의 사설 IP로 바꾼다. 에뮬레이터만 사용할 때는 필요에 따라 `http://10.0.2.2:8080/`을 사용한다.

Android 9+ cleartext 정책 때문에 debug 빌드에만 로컬 HTTP 허용 설정을 둔다. release 빌드는 cleartext를 허용하지 않고 HTTPS 주소만 받도록 분리한다. `INTERNET` 권한은 기존 설정을 유지한다.

### 5.4 UI 상태

`VoiceInteractionUiState` 또는 통합 상태에 최소한 다음 값을 둔다.

```kotlin
enum class InteractionPhase {
  LISTENING,
  CAPTURING,
  ANALYZING,
  SPEAKING,
  ERROR,
}
```

- `recognizedText`: 현재 STT 인식 문구
- `foodName`, `recipe`: 분석 성공 결과
- `interactionPhase`: 현재 진행 상태
- `errorMessage`: 사용자 조치가 가능한 오류 문구
- `isListening`, `isTtsSpeaking`: 접근성 및 상태 표시용 값

`StreamScreen`에는 영상 위를 과도하게 가리지 않는 패널로 인식 문구, 단계별 진행 표시, 음식명, 500자 이내 조리법, 오류/재시도 동작을 표시한다. 카메라 버튼은 유지하고 음성 촬영과 동일한 결과를 내도록 한다.

### 5.5 TTS와 STT 상호 배제

- 분석 성공 시 먼저 결과 UI를 갱신한다.
- TTS 시작 직전에 STT를 `stopListening()`/`cancel()`하고 자동 재시작 예약도 취소한다.
- `TextToSpeech` 초기화와 `ko-KR` 언어 지원 여부를 확인한다. 미지원이어도 텍스트 결과는 정상 제공하고 안내만 표시한다.
- 읽을 문자열은 `음식명 + 조리법`으로 구성하며, 고유 utterance ID를 사용한다.
- `UtteranceProgressListener.onDone` 또는 복구 가능한 `onError`에서 ViewModel 이벤트를 발생시켜 스트림이 여전히 `STREAMING`일 때만 STT를 재개한다.
- 화면 이탈, 스트림 종료, ViewModel 정리 시 TTS를 `stop()`하고 `shutdown()`한다.
- TTS 스피커 출력이 STT로 재입력되는 것을 막기 위해 `SPEAKING` 상태에서는 음성 명령을 절대 실행하지 않는다.

## 6. 단계별 구현 계획

### Phase 0 — 기준선 고정

- [ ] `assembleDebug`, 로컬 단위 테스트, 기존 MockDeviceKit 계측 테스트의 실행 조건을 기록한다.
- [ ] DAT 0.8.0, 카메라 권한, 등록 및 세션/스트림 상태 흐름이 기존대로 동작하는지 확인한다.
- [ ] 분석 서버의 사설 IP, 포트, 엔드포인트와 응답 스키마를 서버 담당자와 확정한다.
- [ ] 테스트용 음식 이미지와 MockDeviceKit 호환 영상(H.264/H.265)을 준비한다.

완료 기준: 기능 추가 전 MockDeviceKit으로 스트림과 버튼 촬영이 성공한다.

### Phase 1 — 상태 및 테스트 가능한 경계 추가

- [ ] `VoiceInteractionUiState`, 명령 정규화기, 촬영 트리거를 추가한다.
- [ ] STT/TTS/분석 서버를 인터페이스로 분리하고 fake 구현을 만들 수 있게 의존성을 주입한다.
- [ ] 화면 버튼을 새 공통 `requestCapture(BUTTON)` 경로로 연결한다.
- [ ] 캡처/분석 중복 방지와 화면 이탈 시 작업 취소 정책을 구현한다.

완료 기준: 기존 버튼 촬영 동작이 유지되고 중복 요청 테스트가 통과한다.

### Phase 2 — STT와 인식 문구 UI

- [ ] `RECORD_AUDIO` 권한 선언과 런타임 요청을 추가한다.
- [ ] `SpeechRecognizerController`를 구현해 partial/final/error 이벤트를 노출한다.
- [ ] 스트리밍 상태에 연동한 시작, 재시작, 일시 중지, 해제를 구현한다.
- [ ] 인식 문구와 듣기 상태를 `StreamScreen`에 표시한다.
- [ ] 최종 `사진 찍어줘` 명령을 공통 `requestCapture(VOICE)`에 연결한다.

완료 기준: Mock 스트리밍 중 인식 문구가 표시되고 명령 1회당 사진 1장만 촬영된다.

### Phase 3 — 로컬 분석 서버 연동

- [ ] HTTP 클라이언트, JSON 직렬화, multipart 업로드 의존성을 추가한다.
- [ ] debug `BuildConfig.ANALYSIS_BASE_URL` 주입과 debug 전용 cleartext 설정을 추가한다.
- [ ] `AnalysisApi`, DTO, `FoodAnalysisRepository` 및 오류 매핑을 구현한다.
- [ ] 촬영 Bitmap을 크기 제한 JPEG로 변환해 업로드한다.
- [ ] 로딩, 성공, 실패, 재시도 상태와 음식명/조리법 UI를 구현한다.
- [ ] 클라이언트 코드/패키지/빌드 산출물에 OpenAI API 키가 없는지 확인한다.

완료 기준: Mock 촬영 이미지가 로컬 서버를 경유해 분석되고 500자 이내 결과가 화면에 표시된다.

### Phase 4 — TTS/STT 조율

- [ ] `TextToSpeechController`와 초기화/언어/종료 처리를 구현한다.
- [ ] 분석 성공 후 결과를 읽고 `SPEAKING` 동안 STT를 멈춘다.
- [ ] TTS 완료/복구 가능한 오류 후, 스트리밍 중일 때만 STT를 재개한다.
- [ ] 스트림 중지, fold/doff, 화면 이탈 시 STT/TTS/네트워크 정리를 검증한다.

완료 기준: TTS 음성이 재촬영 명령으로 오인되지 않고, 읽기가 끝난 뒤 다시 명령을 받을 수 있다.

### Phase 5 — MockDeviceKit 자동/수동 검증

- [ ] fake STT 이벤트로 명령 정규화, 중복 방지, 상태 전이를 단위 테스트한다.
- [ ] MockWebServer 또는 동등한 fake 서버로 성공, timeout, HTTP 오류, 잘못된/500자 초과 응답을 테스트한다.
- [ ] Fake TTS 완료 이벤트로 STT 중지/재개를 테스트한다.
- [ ] MockDeviceKit의 `setCameraFeed()`와 `setCapturedImage()`를 이용한 계측 테스트를 추가한다.
- [ ] 화면 버튼과 음성 명령의 결과가 동일한지 Compose UI 테스트로 검증한다.
- [ ] fold/power-off 중 요청 취소와 UI 복구를 검증한다.

완료 기준: 실제 글래스 없이 핵심 정상 흐름과 주요 실패 흐름이 반복 통과한다.

### Phase 6 — 실제 스마트글래스 확장 검증

- [ ] Meta AI 앱과 글래스 펌웨어의 DAT 0.8.0 호환 버전을 확인한다.
- [ ] 개발 빌드에서는 Developer Mode와 `0` 자격 증명을 사용하거나, 환경에 맞는 Developer Center 자격 증명을 설정한다.
- [ ] 등록 완료, `Wearables.devices`, 카메라 권한, `DeviceSessionState`, `StreamState`를 순서대로 확인한다.
- [ ] 실제 글래스 착용 상태에서 스트리밍, 음성 촬영, 업로드, UI/TTS를 종단간 검증한다.
- [ ] Bluetooth 지연, 네트워크 지연, 주변 소음, fold/doff, 연결 끊김 후 복구를 검증한다.
- [ ] typed `DeviceSessionError`, `StreamError`, 촬영 오류가 로그와 사용자 UI에 노출되는지 확인한다.

완료 기준: 앱 코드의 Mock/실기기 분기 없이 디바이스 제공자만 바뀐 상태로 종단간 흐름이 성공한다.

## 7. 테스트 매트릭스

| 구분 | 시나리오 | 기대 결과 |
|---|---|---|
| STT | 스트리밍 중 `사진 찍어줘` 발화 | 문구 표시 후 사진 1장 촬영 |
| STT | `사진찍어줘`, 주변 구두점 포함 | 정규화 후 동일 동작 |
| STT | 유사하지만 다른 문장 | 문구만 표시하고 촬영하지 않음 |
| 중복 방지 | 같은 final 결과 연속 수신 | 캡처/분석 1회만 실행 |
| 버튼 | 카메라 버튼 누름 | 음성 명령과 같은 촬영/분석 경로 실행 |
| 상태 | 스트림이 `STREAMING` 아님 | 촬영하지 않고 상태 안내 |
| 서버 | 정상 음식 응답 | 음식명/조리법 표시 후 TTS |
| 서버 | timeout/5xx/잘못된 JSON | 오류와 재시도 표시, 앱 유지 |
| 서버 | 500자 초과 조리법 | 계약 위반 처리 또는 안전 제한, 500자 초과 미표시 |
| 보안 | 앱 산출물/로그 검사 | OpenAI API 키 없음 |
| TTS | 결과 읽기 진행 중 | STT와 음성 명령 실행 중지 |
| TTS | 읽기 완료 | 스트림 활성 시 STT 자동 재개 |
| 생명주기 | fold/doff/화면 이탈 | STT/TTS/호출 취소 및 자원 정리 |
| 권한 | 마이크 거부 | 카메라 수동 기능 유지, 음성 기능 안내 |
| Mock | 설정 이미지 촬영 | 설정한 이미지가 분석 요청으로 전달됨 |
| 실기기 | 실제 음식 촬영 | 같은 UI 상태 흐름으로 결과 표시/낭독 |

## 8. 사용자 수동 테스트 절차

### MockDeviceKit

1. 분석 서버를 개발 PC의 `0.0.0.0:<port>`에 실행하고 휴대폰에서 접근 가능한 사설 IP를 확인한다.
2. debug용 `ANALYSIS_BASE_URL`을 `http://<사설-IP>:<port>/`로 설정한다.
3. 앱을 설치하고 Bluetooth, 카메라, 마이크 권한을 허용한다.
4. Debug 메뉴에서 MockDeviceKit을 활성화하고 Ray-Ban Meta를 페어링한다.
5. 모의 글래스를 Power On, Unfold, Don 상태로 만든다.
6. 음식 영상 피드와 촬영용 음식 이미지를 각각 선택한다.
7. 스트리밍을 시작하고 인식 문구 영역이 듣기 상태인지 확인한다.
8. `사진 찍어줘`라고 말해 문구 표시, 1회 촬영, 분석 중 표시, 음식명/조리법 표시 순서를 확인한다.
9. TTS가 재생되는 동안 STT가 멈추고, TTS 완료 뒤 다시 듣기 상태가 되는지 확인한다.
10. 같은 과정을 카메라 버튼으로 실행해 결과 경로가 동일한지 확인한다.
11. 서버 중지, 잘못된 응답, 마이크 권한 거부, 모의 글래스 fold를 각각 시험해 오류와 복구 동작을 확인한다.

### 실제 스마트글래스

1. Meta AI 앱, 글래스 펌웨어, DAT SDK의 호환성을 확인하고 Developer Mode를 활성화한다.
2. 앱 등록과 DAT 카메라 권한 승인을 완료하고 글래스가 `Wearables.devices`에 연결 상태로 나타나는지 확인한다.
3. 휴대폰과 분석 서버가 같은 로컬 네트워크에서 통신 가능한지 확인한다.
4. 실제 글래스를 착용하고 스트리밍을 시작한다.
5. 음성 명령과 화면 버튼을 각각 사용해 실제 음식 촬영부터 UI/TTS까지 종단간 흐름을 확인한다.
6. 조용한 환경과 생활 소음 환경에서 명령 인식과 중복 촬영 여부를 비교한다.
7. TTS 중 재발화, 글래스 fold/doff, Bluetooth 단절, 서버 timeout 후 앱이 안전하게 복구되는지 확인한다.

## 9. 전체 완료 조건

- [ ] 스트리밍 중 STT가 지속되며 인식 문구가 UI에 표시된다.
- [ ] `사진 찍어줘` 명령과 카메라 버튼이 동일한 촬영 함수로 연결된다.
- [ ] 한 명령으로 촬영과 분석이 한 번만 실행된다.
- [ ] 앱은 OpenAI API를 직접 호출하거나 API 키를 포함하지 않는다.
- [ ] debug 빌드에서 설정 가능한 사설 IP `http://` 분석 서버를 사용한다.
- [ ] 음식명과 500자 이내 조리법이 UI에 표시된다.
- [ ] TTS 중 STT가 멈추고, TTS 종료 뒤 스트리밍 중이면 자동 재개한다.
- [ ] MockDeviceKit 정상/오류 시나리오가 먼저 통과한다.
- [ ] 실제 스마트글래스 종단간 테스트가 통과한다.
- [ ] `assembleDebug`, 단위 테스트, lint 및 관련 계측 테스트 결과를 기록한다.
