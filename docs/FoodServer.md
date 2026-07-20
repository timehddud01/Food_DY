# Food Analysis Server

## 목적

`FoodClient` Android 앱이 촬영한 음식 사진을 로컬 개발망의 분석 서버로 전송하면, 서버가 OpenAI API의 `gpt-4o-mini` 모델을 사용해 음식명과 500자 이내 조리법을 반환한다. 앱은 OpenAI API를 직접 호출하지 않고, 서버 주소는 클라이언트의 `local.properties`에 `ANALYZE_SERVER_URL`로 저장해 사용한다.

## 이 문서의 산출물

- Python `FastAPI` 기반 서버 구현 지침
- OpenAI 연동 규칙
- 클라이언트와 맞춘 API 계약
- 요청/응답 JSON 예시
- 실행 방법과 로컬 설정 방법

## 클라이언트 연동 계약

클라이언트 앱은 debug 빌드에서 `BuildConfig.ANALYSIS_BASE_URL`을 사용한다. 이 값은 오직 `local.properties`의 `ANALYZE_SERVER_URL`에서만 주입한다.

```properties
ANALYZE_SERVER_URL=http://192.168.0.10:8080/
```

최종 호출 URL:

```text
POST {ANALYZE_SERVER_URL}/v1/food/analyze
```

## 서버 요구사항

- Python 3.11 이상
- `FastAPI`
- `OpenAI` Python SDK 사용
- 모델은 `gpt-4o-mini`
- 엔드포인트는 `POST /v1/food/analyze`
- 요청 형식은 `multipart/form-data`
- 입력 필드:
  - `image`
  - `locale`
  - `maxRecipeChars`
- 성공 응답 필드:
  - `foodName`
  - `recipe`
  - `requestId`
- 앱 저장소에는 OpenAI API 키를 저장하지 않음

## 구현 프롬프트

아래 프롬프트를 서버 구현 시작점으로 사용한다.

```text
너는 Python FastAPI 백엔드 시니어 개발자다.

다음 계약을 만족하는 음식 분석 서버를 구현하라.

목표:
- Android 앱이 multipart/form-data 로 업로드한 음식 이미지를 분석한다.
- OpenAI API를 사용한다.
- 모델은 gpt-4o-mini 로 고정한다.
- 결과로 음식명과 500자 이내의 한국어 조리법을 반환한다.

기술 요구사항:
- Python 3.11 이상
- FastAPI
- Pydantic 응답 모델 사용
- OpenAI Python SDK 사용
- OPENAI_API_KEY 환경 변수로 인증한다.
- 요청마다 requestId(UUID)를 생성한다.
- 로그에는 requestId, 상태 코드, 오류 분류만 남기고 이미지 바이트와 API 키는 남기지 않는다.

HTTP 계약:
- POST /v1/food/analyze
- multipart 필드:
  - image: 이미지 파일
  - locale: 문자열, 기본값 ko-KR
  - maxRecipeChars: 정수, 기본값 500

성공 응답:
- HTTP 200
- JSON:
  - foodName: 공백이 아닌 문자열
  - recipe: 공백이 아닌 문자열, Unicode 기준 500자 이하
  - requestId: 서버 생성 UUID

오류 응답:
- JSON:
  - requestId: 서버 생성 UUID
  - code: not_food | invalid_request | upstream_error | contract_violation | internal_error
  - message: 설명 문자열

동작 규칙:
- 업로드 이미지를 분석해 음식 여부를 먼저 판단한다.
- 음식이 아니면 HTTP 422와 code=not_food 를 반환한다.
- 조리법은 한국어로 작성한다.
- 조리법이 maxRecipeChars 를 넘지 않도록 제한한다.
- OpenAI 응답이 비어 있거나 파싱 실패면 502 또는 500 계열 오류를 반환한다.
- 응답은 항상 JSON 을 유지한다.

OpenAI 호출 규칙:
- 모델은 반드시 gpt-4o-mini 를 사용한다.
- 이미지 입력을 포함한 요청을 보낸다.
- 구조화된 결과로 isFood, foodName, recipe 를 얻는다.

산출물:
- main.py
- requirements.txt
- .env.example
- README.md
- curl 테스트 예시
```

## 권장 프로젝트 구조

```text
food-analysis-server/
├─ main.py
├─ requirements.txt
├─ .env.example
└─ README.md
```

## 권장 FastAPI 스켈레톤

```python
from uuid import uuid4

from fastapi import FastAPI, File, Form, UploadFile
from fastapi.responses import JSONResponse
from pydantic import BaseModel

app = FastAPI()


class AnalyzeSuccess(BaseModel):
    foodName: str
    recipe: str
    requestId: str


class AnalyzeError(BaseModel):
    requestId: str
    code: str
    message: str


@app.post("/v1/food/analyze")
async def analyze_food(
    image: UploadFile = File(...),
    locale: str = Form("ko-KR"),
    maxRecipeChars: int = Form(500),
):
    request_id = str(uuid4())

    if not image.content_type or not image.content_type.startswith("image/"):
        return JSONResponse(
            status_code=400,
            content=AnalyzeError(
                requestId=request_id,
                code="invalid_request",
                message="image field must be an image upload.",
            ).model_dump(),
        )

    return AnalyzeSuccess(
        foodName="예시 음식명",
        recipe="예시 조리법",
        requestId=request_id,
    ).model_dump()
```

## OpenAI 프롬프트 가이드

시스템 프롬프트 예시:

```text
너는 음식 사진 분석기다.
이미지를 보고 음식인지 먼저 판단하라.
음식이면 한국어 JSON 필드 isFood, foodName, recipe 를 생성하라.
recipe 는 Unicode 기준 500자를 넘기면 안 된다.
음식이 아니면 isFood=false 로 반환하라.
```

개발자 프롬프트 예시:

```text
반드시 JSON 으로만 답하라.
형식:
{
  "isFood": true,
  "foodName": "string",
  "recipe": "string"
}

음식이 아니면:
{
  "isFood": false,
  "foodName": "",
  "recipe": ""
}
```

## 요청 예시

실제 HTTP 요청은 multipart 이지만, 데이터 의미를 JSON 으로 표현하면 다음과 같다.

```json
{
  "image": "<binary jpeg bytes>",
  "locale": "ko-KR",
  "maxRecipeChars": 500
}
```

`curl` 예시:

```bash
curl -X POST "http://127.0.0.1:8080/v1/food/analyze" \
  -F "image=@sample-food.jpg;type=image/jpeg" \
  -F "locale=ko-KR" \
  -F "maxRecipeChars=500"
```

## 성공 응답 예시

```json
{
  "foodName": "김치볶음밥",
  "recipe": "팬에 기름을 두르고 김치와 대파를 볶은 뒤 밥을 넣어 고루 섞습니다. 간을 맞춘 뒤 참기름과 김가루를 더해 마무리합니다.",
  "requestId": "7cc7f6d7-8908-465f-9b67-9c5efc9cd5be"
}
```

## 오류 응답 예시

음식 아님:

```json
{
  "requestId": "66e7dc1a-ff26-452b-b1fc-0ac19f1794f0",
  "code": "not_food",
  "message": "The uploaded image does not appear to contain food."
}
```

잘못된 요청:

```json
{
  "requestId": "af9a4329-bd9d-44ad-a687-4d9c09940d7f",
  "code": "invalid_request",
  "message": "image field must be an image upload."
}
```

업스트림 실패:

```json
{
  "requestId": "210f4f2b-c2b7-42b5-9638-c53c47ddc5a8",
  "code": "upstream_error",
  "message": "Failed to obtain a valid response from OpenAI."
}
```

## 권장 requirements.txt

```text
fastapi
uvicorn[standard]
openai
python-multipart
pydantic
python-dotenv
```

## 환경 변수 예시

```env
OPENAI_API_KEY=sk-...
OPENAI_MODEL=gpt-4o-mini
```

## 실행 예시

```bash
uvicorn main:app --host 0.0.0.0 --port 8080
```

## 예상 실행 경과

1. 서버를 실행하면 `/v1/food/analyze`가 대기한다.
2. 앱이 사진을 촬영한 뒤 multipart 요청을 전송한다.
3. 서버가 이미지와 `locale`, `maxRecipeChars`를 검증한다.
4. 서버가 OpenAI에 이미지 분석 요청을 보낸다.
5. 성공 시 음식명과 조리법을 JSON으로 반환한다.
6. 실패 시 `requestId`를 포함한 JSON 오류를 반환한다.

## 사용자 테스트 절차

1. 서버 프로젝트에 `OPENAI_API_KEY`를 설정한다.
2. `uvicorn main:app --host 0.0.0.0 --port 8080`으로 서버를 실행한다.
3. 클라이언트 프로젝트의 `local.properties`에 `ANALYZE_SERVER_URL=http://<개발PC-IP>:8080/`를 넣는다.
4. 앱 debug 빌드를 실행한다.
5. MockDeviceKit 또는 실제 촬영으로 음식 사진을 전송한다.
6. 성공 시 음식명과 500자 이하 조리법이 보이는지 확인한다.
7. 서버를 중지하고 다시 촬영해 분석 실패 메시지와 재분석 동작을 확인한다.

## 주의사항

- 앱 저장소에 OpenAI API 키를 추가하지 않는다.
- 서버 로그에 이미지 원본, Base64, Authorization 헤더를 남기지 않는다.
- release 앱은 로컬 cleartext 서버를 허용하지 않는 현재 설정을 유지한다.
