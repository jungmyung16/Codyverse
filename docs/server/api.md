# 코디버스 API와 실시간 통신 명세

## 공통 규칙

- 운영 웹은 HTTPS로 API를 요청하고, Nginx를 통해 `wss://<API 호스트>/ws/harbor`에 연결한다.
- HTTP 본문과 WebSocket 메시지는 JSON을 사용한다. `playerId`, `questionId`, `answerId`는 문자열이다. `playerId`는 내부 사용자 ID이며 디스코드 ID와 표시 이름은 사용자 식별을 위해 서로 구분한다.
- 응답 시각은 시간대가 포함된 ISO 8601 형식으로 반환한다. 게시판의 날짜 판정은 한국 시간(`Asia/Seoul`) 및 서버 시계를 기준으로 한다. `questionDate`는 `YYYY-MM-DD` 형식이다.

## 디스코드 로그인과 세션

1. 웹의 로그인 버튼이 브라우저를 API의 `GET /oauth2/authorization/discord`로 이동시킨다. Spring Security는 OAuth2 Authorization Code 흐름으로 `identify`와 `guilds.members.read`를 요청한다.
2. 디스코드가 호출하는 주소는 `GET /login/oauth2/code/discord`다. Spring이 `state`를 검증하고 인증 코드를 교환한다. `/users/@me`에서 사용자 ID를 확인하고, `/users/@me/guilds/{guildId}/member`에서 운영 설정에 등록된 코디세이 디스코드 서버의 멤버 여부를 확인한다. 이 조회는 사용자가 동의한 권한으로 처리한다. [Discord OAuth2 권한](https://docs.discord.com/developers/topics/oauth2#shared-resources-oauth2-scopes) · [Discord 사용자 API](https://docs.discord.com/developers/resources/user#get-current-user-guild-member) · [Spring Security 콜백](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html)
3. 멤버 확인 성공 시 디스코드 사용자 ID로 사용자 정보를 등록하거나 갱신하고, 코디버스 세션을 발급한다. 표시 이름은 서버 닉네임을 우선하며, 비어 있으면 디스코드 표시 이름과 사용자 이름 순으로 사용한다. 서비스 안에서는 표시 이름을 편집할 수 없다.
4. 콜백이 끝나면 설정된 프론트 입장 화면으로 돌아간다. 웹은 성공(`auth=ok`), 비멤버(`auth=not-member`), 인증이나 조회 실패(`auth=failed`)를 구분한다. 서버는 가입 기록이 없다는 응답과 디스코드 응답 지연·호출 제한·서버 오류를 구분한다. 비멤버에게는 입장 제한을 안내하며, 실패한 경우 로그인 버튼으로 재시도할 수 있다. 성공 여부는 웹의 쿼리 값과 별개로 `GET /api/session`에서 검증한다. OAuth 토큰이나 세션 ID를 리디렉션 주소에 포함하지 않는다.

- 인증된 세션은 Spring 메모리에 둔다. 로그인 성공 시 활동을 시작하고 **마지막 활동 후 8시간 또는 로그인 후 24시간 중 이른 시점**에 만료한다. `expiresAt`은 이 시각을 ISO 8601로 나타낸 값이다. 만료된 세션은 갱신할 수 없다. 세션 ID는 API 호스트의 쿠키로 발급한다. `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/`, `Max-Age`는 만료까지 남은 초(최대 28800)로 설정한다. 같은 브라우저에 쿠키가 남아 있으면 브라우저를 닫았다가 다시 열어도 유효한 세션을 사용할 수 있다. [MDN 쿠키 속성](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie)
- 프론트와 API는 같은 기본 도메인 아래의 HTTPS 호스트를 사용한다. 브라우저의 API 요청에는 `credentials: "include"`를 사용하고, API CORS는 운영 프론트 출처의 인증 정보 포함 요청을 허용한다. WebSocket 핸드셰이크도 허용된 프론트 출처와 유효한 세션을 확인한다. [MDN CORS](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS#requests_with_credentials) · [Spring Security WebSocket 인증](https://docs.spring.io/spring-security/reference/servlet/integrations/websocket.html#websocket-authentication)
- `POST`·`PUT`·`PATCH`·`DELETE` 요청에는 `GET /api/csrf`의 `headerName`과 `token`을 사용한다. 로그아웃하거나 세션이 만료되면 Spring에서 인증 상태와 연결된 WebSocket을 종료한다. Spring 재시작으로 메모리 세션을 잃으면 로그인 화면으로 돌아간다. 코디세이 디스코드 서버 멤버 여부는 디스코드 로그인마다 다시 확인한다. [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)
- 클라이언트는 이동·채팅·답변 작성 등 사용자 입력을 `POST /api/session/activity`로 알린다. 서버는 유효한 요청을 받은 시각을 사용한다. WebSocket 활동도 이 HTTP 요청으로 전달한다. 세션 조회, 자동 요청, Ping/Pong 자체는 활동으로 처리하지 않는다.

## HTTP API

OAuth 시작과 콜백은 브라우저 이동으로 처리한다. 아래 API는 유효한 코디버스 세션을 요구한다. 브라우저가 로그인 화면을 다시 열 때 `GET /api/session`의 `401` 응답으로 재로그인 여부를 판단한다.

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/session` | 없음 | `200`과 `{ playerId, displayName, expiresAt }` |
| `POST /api/session/activity` | CSRF 헤더, 본문 없음 | `200`과 `{ expiresAt }`, 세션 쿠키 갱신 |
| `GET /api/csrf` | 없음 | `200`과 `{ headerName, token }` |
| `POST /logout` | CSRF 헤더 | `204`와 세션·열린 연결 종료 |
| `GET /api/harbor/entry` | 없음 | 초기 산책 배포에 사용하는 `200`과 `{ mapId, x, y, direction, avatarId, equipment }`. 좌표는 기본 부두 시작점이며 `equipment`는 로그인한 사용자의 저장된 코디로, 빈 슬롯은 `null`이다. |
| `GET /api/avatar/appearance` | 없음 | `200`과 `{ avatarId, equipment }`. 미선택 상태의 `avatarId`는 `null`이다. |
| `PUT /api/avatar/appearance` | CSRF 헤더와 `{ avatarId, equipment }` | `200`과 저장된 기본 아바타 및 세 슬롯 |
| `GET /api/avatar/items` | 없음 | `200`과 `{ items: [{ id, name, slotType }] }` |
| `PUT /api/avatar/equipment` | `{ hat, faceAccessory, handheld }` | `200`과 저장된 세 슬롯의 값을 담은 동일 형식의 객체 |
| `GET /api/questions/today` | 없음 | `200`과 `{ question: { id, questionDate, body } }`. 등록된 질문이 없으면 `{ question: null }`. |
| `GET /api/questions/{questionId}/answers` | 없음 | `200`과 `{ answers: [Answer] }`. 답변이 없으면 빈 배열. |
| `POST /api/questions/{questionId}/answers` | `{ body }` | `201`과 등록된 `Answer` |
| `PATCH /api/answers/{answerId}` | `{ body }` | `200`과 수정된 `Answer` |
| `DELETE /api/answers/{answerId}` | 없음 | `204` |

`Answer`의 필드는 `id`, `questionId`, `authorId`, `displayName`, `body`, `createdAt`이다. `authorId`는 작성자의 내부 사용자 ID다. 웹은 `GET /api/session`의 `playerId`와 비교해 본인 답변의 수정·삭제 버튼을 표시하고, 서버가 실제 권한을 검증한다.

`POST /api/questions/17/answers` 응답 예시.

```json
{
  "id": "32",
  "questionId": "17",
  "authorId": "42",
  "displayName": "부두 산책자",
  "body": "오늘은 방파제에서 잠깐 쉬었어요.",
  "createdAt": "2026-12-15T03:10:00Z"
}
```

### 아바타 코디

- 첫 아이템은 공용 아이템 9개를 Flyway로 등록한다. 항목과 ID는 [ERD의 초기 아이템](erd.md#초기-아이템)을 따른다. `slotType`의 값은 `HAT`, `FACE_ACCESSORY`, `HANDHELD`다. 웹은 각 ID에 해당하는 스프라이트를 연결한다.
- 웹은 `hat`, `faceAccessory`, `handheld` 세 필드를 모두 명시하며, 각 값은 아이템 ID 문자열 또는 `null`이다. 필드 누락·추가 필드·다른 JSON 타입은 `400 INVALID_REQUEST`, 존재하지 않는 아이템 ID·빈 문자열·슬롯 불일치는 `400 INVALID_EQUIPMENT`로 응답한다. 비운 슬롯에는 `null`을 넣는다. 예를 들어 `{"hat":"hat_sailor","faceAccessory":null,"handheld":null}`로 보낸다. Spring은 아이템 존재 여부와 슬롯을 검증한 뒤 한 트랜잭션에서 저장한다. 실패하면 이전 상태를 유지하고, 저장 성공 후 같은 항구에 변경 이벤트를 전달한다.
- 초기 입장 응답과 WebSocket 접속자 정보에서도 같은 `equipment` 객체를 사용한다. 저장 기록이 없는 사용자는 세 필드가 모두 `null`이다. 저장 응답 및 실시간 변경 이벤트에서도 빈 슬롯 필드를 생략하지 않는다. 실시간 입장과 재접속 시 최신 DB 값을 읽어 스냅샷에 포함하며, 재접속 유예 중에 저장된 코디도 해당 아바타에 반영한다.

### P4 확장 기본 아바타 선택

아래 외형 계약은 최초 선택 및 아이템 창의 변경에 사용한다.

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/avatar/appearance` | 로그인 세션 | `200 { avatarId, equipment }` |
| `PUT /api/avatar/appearance` | CSRF 헤더와 `{ avatarId, equipment }` | `200 { avatarId, equipment }` |

- `avatarId`는 `harbor-spirit`(항구 정령), `baby-seal`(아기 물범), `sea-otter`(바다 해달) 중 하나다. 외형 조회에 한해 `null`은 미선택을 나타낸다. `equipment`는 기존 세 슬롯 객체와 같은 형식이다.
- 최초 외형 조회에서 ID가 `null`이면 사용자가 기본 아바타를 선택하고 기존 장착 상태와 함께 저장한다. 이후 아이템 창에서도 같은 통합 외형 저장 요청을 사용한다. 서버는 로그인 계정의 기본 아바타와 세 슬롯 전체를 검증·저장하며 한 필드라도 실패하면 이전 저장 상태를 유지한다.
- 기존 세션과 슬롯 전용 API를 유지한다. 슬롯 전용 저장은 기본 아바타 ID를 유지한다. 타입 오류나 필드 누락은 400 `INVALID_REQUEST`, 미지원 ID 또는 저장 요청의 `avatarId: null`은 400 `INVALID_AVATAR`, 기존 슬롯 오류는 400 `INVALID_EQUIPMENT`로 응답한다.
- 미선택 계정의 `GET /api/harbor/entry`는 409 `AVATAR_SELECTION_REQUIRED`로 응답하며, 선택 성공 후 입장 응답에 `avatarId`를 추가한다. 미선택 계정이 WebSocket 입장을 시도하면 플레이어 등록 전 `ERROR`의 `AVATAR_SELECTION_REQUIRED`를 전송하고 소켓을 종료한다.
- 실시간 `Player`에 `avatarId`를 추가하고, 스냅샷과 플레이어 입장 이벤트 및 `EQUIPMENT_CHANGED`의 payload에 저장된 ID를 포함한다. 변경 이벤트 payload는 `{ playerId, avatarId, equipment }`이며 아바타와 장착 상태를 함께 갱신한다. 이동·채팅·손인사 등의 메시지 형식은 기존 규칙을 사용한다.
- [서버 완료 기록](plans/completed/p4-avatar-selection.md) · [클라이언트 완료 기록](../client/plans/completed/p4-avatar-selection.md)

### 오늘의 질문과 답변

- 운영 담당자가 날짜별 질문을 미리 등록한다. 한국 시간 자정에 해당 날짜의 질문이 바뀐다. 지난 질문과 답변은 DB에 보관하며 첫 버전 게시판 API는 오늘 질문과 답변을 제공한다.
- 사용자는 질문당 답변 하나를 등록할 수 있다. 오늘 질문에 남긴 자기 답변만 수정하거나 삭제할 수 있다. 등록·수정·삭제 시 서버에서 질문 날짜와 소유자를 검증한다.
- 작성 중 날짜가 바뀌어 이전 질문을 대상으로 요청하면 `409 QUESTION_CHANGED`를 반환한다. 웹은 작성 내용을 유지하고 오늘 질문을 다시 불러올 수 있게 안내한다.

### HTTP 오류

오류 응답은 `{ "code": "QUESTION_CHANGED", "message": "오늘의 질문이 바뀌었어요." }`와 같은 형식이다. 웹은 `code`에 따라 안내와 재시도 동작을 선택한다.

| 상태와 코드 | 발생 조건 |
| --- | --- |
| `400 INVALID_REQUEST` | 요청 필드가 누락되거나 형식이 잘못됨, 본문이 비어 있음 |
| `400 INVALID_EQUIPMENT` | 아이템 ID가 없거나 해당 슬롯에 넣을 수 없음 |
| `400 INVALID_AVATAR` | 기본 아바타 ID가 없거나 지원하지 않는 값임 |
| `401 SESSION_REQUIRED` | 유효한 코디버스 세션이 없음 |
| `403 FORBIDDEN` | 다른 사용자의 답변을 수정·삭제하려 함 |
| `403 CSRF_INVALID` | 상태 변경 요청의 CSRF 헤더가 누락되거나 유효하지 않음 |
| `404 NOT_FOUND` | 질문 또는 답변 ID가 존재하지 않음 |
| `409 AVATAR_SELECTION_REQUIRED` | 기본 아바타를 선택하기 전에 HTTP 항구 입장을 요청함 |
| `409 QUESTION_CHANGED` | 오늘 날짜가 아닌 질문 또는 해당 질문의 답변을 대상으로 요청함 |
| `409 ANSWER_ALREADY_EXISTS` | 같은 사용자가 같은 질문에 이미 답변을 등록함 |
| `500 INTERNAL_ERROR` | 서버 또는 저장소 처리 실패 |

### 로컬 개발용 로그인

`POST /api/dev/login`은 `local` 프로필에서 `LOCAL_TEST_LOGIN_ENABLED=true`를 설정한 경우에만 등록된다. `prod` 프로필이 함께 활성화된 경우에도 개발 로그인을 사용할 수 없다. 서버는 로컬 루프백 주소에서 온 요청과 `app.web-origin`에 정확히 일치하는 `Origin` 헤더를 요구한다.

요청 본문은 JSON으로 `{"testUser":"player-1"}`을 전달한다. `testUser`는 소문자 영문 또는 숫자로 시작하는 1~32자의 소문자 영문·숫자·하이픈으로 구성한다. 서버가 `test:` 접두사를 붙여 로컬 개발 DB의 사용자를 등록하거나 조회하며 같은 식별자로 로그인하면 기존 내부 사용자 ID를 반환한다.

응답은 `200`과 `GET /api/session`과 동일한 `{ playerId, displayName, expiresAt }` 형식이다. 새 HTTP 세션을 발급하고 기존 요청의 세션 쿠키를 교체한다. 기존 `JSESSIONID` 쿠키, 활동 후 8시간·로그인 후 24시간 만료, 활동 갱신, CSRF 및 로그아웃 규칙이 적용된다. 초기 개발 로그인 `POST` 요청에만 인증·CSRF 예외를 적용한다.

요청 본문이 유효하지 않으면 `400 INVALID_REQUEST`, 로컬 주소 또는 허용 출처 조건을 만족하지 않으면 `403`을 반환한다. 비활성 환경에서는 유효한 인증 없이 요청하면 기존 `401 SESSION_REQUIRED` 응답을 받는다. [실행 방법](../../client/README.md#로컬-다중-접속-검증)

## WebSocket 연결과 입장

- 실시간 배포에서는 세션 확인과 저장된 기본 아바타 확인 후 `/ws/harbor`에 연결한다. Spring은 공용 맵의 분산 시작점 `spawn-01`~`spawn-08` 가운데 빈 칸부터 배정하고, 모든 칸을 사용 중이면 현재 점유가 적은 칸을 공유한다. 대표점 `default`는 초기 HTTP 입장에 사용한다. 첫 메시지로 `HARBOR_SNAPSHOT`을 보낸다. 웹은 이 메시지와 필요한 에셋을 받은 뒤 시작 좌표를 중심으로 화면을 확대하고 조작을 활성화한다. 초기 연결에 실패하면 입장 화면에서 재시도를 안내한다.
- 정상 퇴장은 `LEAVE` 또는 로그아웃으로 처리하고 다른 접속자에게 즉시 알린다. 명시적 퇴장 및 로그인 종료 이외의 연결 종료는 서버가 감지한 시점부터 **5초** 동안 마지막 위치에 아바타를 남긴다. 유예 중에는 마지막 위치에서 정지한 아바타가 접속자 목록에 포함된다. 같은 로그인 세션으로 만료 시각 전에 돌아오면 그 위치에서 이어가고, 감지 시점으로부터 5초에 도달하면 퇴장 이벤트를 보낸다. 유예 중 다른 로그인 세션으로 같은 계정이 접속해도 유예 상태를 제거하고 분산 입장한다.
- 계정당 활성 아바타는 하나다. 이미 활성 연결이 있는 계정으로 새 연결이 들어오면 기존 아바타의 위치와 코디를 유지하고 정지 상태로 시작하며, 이전 연결에 `SESSION_REPLACED`를 보낸 뒤 닫는다. 이전 로그인 세션 자체는 유지하며 해당 세션의 이후 로그아웃이나 만료가 다른 로그인 세션의 새 연결을 종료하지 않도록 한다. 이전 연결은 자동 재접속을 멈춘다. 다른 접속자에게 퇴장·입장 이벤트를 다시 보내지 않는다.
- 세션 만료 시 열린 연결에 `SESSION_EXPIRED`를 보내고 종료한다. 유예 중인 아바타도 로그인 세션의 로그아웃 또는 만료 시 즉시 제거한다. 웹은 이 경우 재접속 대신 로그인 화면으로 이동한다.

### 메시지 형식

모든 메시지는 `{ "type": "이벤트명", "payload": {} }` 형식이다. 웹에서 보낸 메시지의 발신자는 Spring이 연결된 세션과 현재 활성 연결 정보로 식별한다. JSON이나 필드가 잘못되었거나 지원하지 않는 이벤트를 받으면 발신자에게 `ERROR`의 `INVALID_MESSAGE`를 보낸다. `MOVE`, `WAVE`, `CHAT_SEND`, `LEAVE`를 지원한다.

`Player`는 `{ playerId, displayName, x, y, direction, moving, avatarId, equipment }`를 가진다. `x`와 `y`는 맵 왼쪽 위가 원점인 아바타 발 중앙의 픽셀 좌표다. `direction`은 `UP`, `DOWN`, `LEFT`, `RIGHT` 중 하나이고 `moving`은 이동 여부를 나타내는 불리언이다.

`HARBOR_SNAPSHOT` 예시.

```json
{
  "type": "HARBOR_SNAPSHOT",
  "payload": {
    "mapId": "harbor",
    "self": {
      "playerId": "42",
      "displayName": "부두 산책자",
      "x": 120,
      "y": 256,
      "direction": "UP",
      "moving": false,
      "avatarId": "baby-seal",
      "equipment": { "hat": "hat_sailor", "faceAccessory": null, "handheld": null }
    },
    "players": []
  }
}
```

**웹 → Spring**

| 이벤트 | `payload` | 처리 |
| --- | --- | --- |
| `MOVE` | `{ x, y, direction, moving, seq }` | 이동 중 100ms마다 전송한다. 정지할 때 최종 좌표를 즉시 보낸다. `seq`는 한 연결 안에서 순서대로 증가한다. |
| `WAVE` | `{}` | 손인사 요청 |
| `CHAT_SEND` | `{ channel, body, requestId }` | `channel`은 `BUBBLE` 또는 `GLOBAL`이다. 앞뒤 공백을 제거한 본문은 유니코드 코드 포인트 기준 1~200자다. `requestId`는 웹에서 전송 결과와 입력 내용을 연결하는 비어 있지 않은 최대 128자의 문자열이다. |
| `LEAVE` | `{}` | 항구에서 명시적으로 나감. 이후 로그인 세션은 재입장에 사용할 수 있다. |

**Spring → 웹**

| 이벤트 | `payload` | 수신 대상과 처리 |
| --- | --- | --- |
| `HARBOR_SNAPSHOT` | `{ mapId, self: Player, players: Player[] }` | 연결한 사용자에게만 보낸다. `players`에는 자신을 제외한 현재 아바타가 있다. |
| `PLAYER_JOINED` | `{ player: Player }` | 같은 항구의 다른 접속자에게 보낸다. |
| `PLAYER_MOVED` | `{ playerId, x, y, direction, moving }` | 같은 항구의 다른 접속자에게 보낸다. 웹은 좌표 사이를 보간해 그린다. |
| `PLAYER_LEFT` | `{ playerId }` | 같은 항구의 다른 접속자에게 보내고 해당 아바타를 제거한다. |
| `POSITION_CORRECTED` | `{ x, y, direction, moving, seq }` | 거부된 이동의 발신자에게 마지막 허용 상태를 보낸다. |
| `SESSION_REPLACED` | `{}` | 이전 연결에만 보내고, ‘다른 창에서 접속했어요’를 보여준다. |
| `SESSION_EXPIRED` | `{}` | 만료된 연결에 보내고 재로그인을 안내한다. |
| `WAVE` | `{ playerId }` | 발신자와 주변 128픽셀 이내의 접속자에게 보낸다. |
| `CHAT_MESSAGE` | `{ playerId, displayName, channel, body, sentAt, requestId? }` | 발신자와 채널에 해당하는 수신자에게 보낸다. `sentAt`은 서버의 ISO 8601 UTC 시각 문자열이다. `requestId`는 발신자에게만 돌려준다. |
| `EQUIPMENT_CHANGED` | `{ playerId, avatarId, equipment }` | HTTP 저장 성공 후 기본 아바타와 세 슬롯을 같은 항구의 접속자들에게 보낸다. |
| `ERROR` | `{ code, message, requestId?, retryAfterMs? }` | 해당 요청을 보낸 사용자에게 오류를 알린다. 채팅 전송 오류에는 유효하게 읽은 원래 `requestId`를 돌려준다. `CHAT_RATE_LIMITED`는 재시도까지 남은 시간을 정수 밀리초로 올림한 `retryAfterMs`를 포함한다. |

### 이동과 교류 규칙

- 웹은 로컬 이동을 즉시 표시한다. Spring은 이동 속도와 바다·건물·가구의 충돌을 검증하고 허용한 좌표만 공유한다. 아바타끼리는 통과할 수 있다. 이동 검증의 초기 구현 기준은 초당 80px, 발 중앙 기준 12×8px 충돌 영역이다. 서버가 관측한 경과 시간에 따라 이동 허용량을 누적하며 최대 300ms분(24px)까지 유지한다. 직선 및 축별 이동 경로를 검사해 장애물 내부와 관통 이동을 거부한다. `seq`는 0 이상의 안전한 JavaScript 정수 범위에서 증가해야 하며, 이전에 처리한 순번 이하는 무시한다. 새 연결에서는 순번을 초기화한다. 거부된 이동의 순번도 처리된 순번에 포함한다. 좌표·충돌 허용 기준은 클라이언트 P3 연동 시 검증한다.
- 손인사와 말풍선은 전송 시점에 서버가 인정한 좌표를 기준으로 발신자와 주변 **8타일(128픽셀) 이내**에게 전달한다. 전체 채팅은 같은 항구의 모든 접속자에게 전달한다. 말풍선과 전체 채팅은 별도 모드다.
- Spring은 채팅 두 채널을 합산해 내부 사용자 ID당 최근 **10초에 최대 5개**, 전송 사이 **최소 1초**를 적용한다. 최근 10초 윈도우에서 정확히 10초가 지난 기록은 제거하고 1초 경계에 도달하면 다른 제한도 충족할 때 전송을 허용한다. 유효한 제한 기록은 재접속·연결 교체·퇴장 후 재입장 또는 재로그인에도 유지한다. 한도에 걸리면 발신자에게만 `ERROR`의 `CHAT_RATE_LIMITED`를 보내며, 웹은 입력값을 유지한다. 형식 오류와 전송 제한으로 거부된 요청은 허용 횟수에 포함하지 않는다.
- 채팅 본문의 앞뒤 유니코드 공백 및 BOM은 제거하며 줄바꿈, ISO 제어 문자 및 잘못된 유니코드 서로게이트는 거부한다. 요청 ID에도 동일한 문자 유효성 규칙을 적용하고 원래 문자열을 반환한다. 필수 필드·타입·채널 또는 본문 범위가 잘못된 요청은 `INVALID_MESSAGE`를 반환한다. 요청 ID를 해석할 수 없는 경우에는 공통 오류를 반환한다.
- 말풍선은 5초간 표시하고, 새 말풍선이 오면 같은 아바타의 기존 말풍선을 교체한다. 전체 채팅은 웹이 현재 접속 중 받은 최근 50개를 표시한다. 첫 버전의 채팅 기록은 화면에서만 유지하고, 재접속 후에는 새로 받은 메시지부터 표시한다.

[시스템 구조](../architecture.md) · [ERD](erd.md) · [작업 분해 구조](../wbs.md) · [배포 계획](../deployment.md)
