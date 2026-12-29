# 서버 설계

`server/`의 Gradle 프로젝트 이름은 `server`다. 서버 JAR 파일 이름에는 `codyverse-server` 접두사를 사용한다. Java 25와 Spring Boot를 사용하며, 한 애플리케이션에서 HTTP와 WebSocket을 처리한다. 기능을 구현할 때 시작 클래스가 있는 `com.codyverse.server` 아래에 도메인별 패키지를 추가한다.

## 실행 환경 설정

서버 실행 시 `SPRING_PROFILES_ACTIVE`에 `local` 또는 `prod`를 지정한다. [공통 설정](../../server/src/main/resources/application.yaml)에 PostgreSQL, JPA, Flyway, Discord OAuth2, 세션 설정을 두고 환경별로 필요한 값만 덮어쓴다.

| 항목 | [로컬 설정](../../server/src/main/resources/application-local.yaml) | [운영 설정](../../server/src/main/resources/application-prod.yaml) |
| --- | --- | --- |
| API 기본 주소 | `http://localhost:8080` | `API_BASE_URL`에 공개 HTTPS 주소 지정 |
| 웹 출처 | `http://localhost:5173` | `WEB_ORIGIN`에 웹의 HTTPS 출처 지정 |
| 세션 쿠키 `Secure` | 꺼짐 | 켜짐 |
| 애플리케이션 로그 | `DEBUG` | `INFO` |
| springdoc 도입 시 API 문서와 Swagger UI | 켜짐 | 꺼짐 |

1. [루트 환경 변수 예시](../../.env.example)의 서버 영역을 참고해 IntelliJ 실행 구성의 환경 변수 또는 서버 프로세스의 실행 환경에 값을 넣는다. 로컬에서 루트 `.env`를 사용한다면 실행 도구에서 해당 파일을 불러오도록 지정한다. 실제 비밀값은 환경 변수로만 전달한다.
2. `DB_URL`에는 PostgreSQL JDBC 주소를, `DB_USERNAME`과 `DB_PASSWORD`에는 접속 정보를 지정한다. Flyway가 스키마를 관리하고 JPA가 매핑을 검증한다.
3. Discord 앱의 `DISCORD_CLIENT_ID`, `DISCORD_CLIENT_SECRET`과 부트캠프 서버의 `DISCORD_GUILD_ID`를 지정한다. API 기본 주소와 웹 출처는 끝에 슬래시를 붙이지 않는다. Discord 개발자 포털에 API 기본 주소 뒤에 `/login/oauth2/code/discord`를 붙인 콜백을 등록한다. 로컬 기본값은 `http://localhost:8080/login/oauth2/code/discord`다.

### 인증 구현 시 연결할 설정

- `app.discord.guild-id`는 멤버 조회에, `app.web-origin`은 로그인 복귀 주소와 HTTP·WebSocket 허용 출처 검증에 사용한다. 두 값은 인증과 실시간 연결 코드에서 읽어 적용해야 한다.
- 서버 시각으로 로그인 성공 시각과 마지막 활동 시각을 기록한다. 두 시각에서 각각 24시간과 8시간을 더한 값 중 이른 시점에 세션과 연결된 WebSocket을 종료한다. 서블릿의 비활성 제한만으로는 자동 요청을 구별할 수 없어 별도로 검사한다. 활동 요청 성공 시 쿠키 수명을 남은 시간으로 갱신한다. [로그인과 세션 규칙](api.md#디스코드-로그인과-세션)

### 로컬 다중 접속 검증

- 로컬 개발 DB를 사용하고 서버 실행 환경에 `LOCAL_TEST_LOGIN_ENABLED=true`를 지정하면 `LocalTestLoginController`가 개발 로그인 API를 제공한다. 기본값은 `false`이며 `local`과 `prod`가 함께 활성화되면 API와 인증 예외가 모두 비활성화된다.
- 개발 로그인은 루프백 요청 및 허용된 웹 출처를 확인하고 `UserService`로 `test:` 접두사의 사용자 ID를 등록·재사용한다. `CodyversePrincipal`, Spring Security 인증 컨텍스트, `LoginSessions`를 사용하며 로그인 세션이 이미 있는 경우 기존 세션과 연결을 정리하고 새 세션을 발급한다.
- Playwright가 독립 브라우저 컨텍스트마다 이 API를 요청하고 HTTP 세션 및 WebSocket 연결을 검증한다. 로컬 Vite 개발 프록시는 `/ws/harbor`의 업그레이드 요청도 서버로 전달한다. [개발 로그인 API](api.md#로컬-개발용-로그인) · [실행 방법](../../client/README.md#로컬-다중-접속-검증)

## 패키지와 책임

```text
server/src/main/java/com/codyverse/server/
├── CodyverseServerApplication.java
├── auth/          디스코드 멤버 확인, 로그인, 세션 만료와 로그아웃
├── user/          디스코드 ID와 내부 사용자 ID 연결, 표시 이름 관리
├── harbor/        맵, 부두 입장, 아바타 위치, 이동 검증과 주변 사용자 탐색
├── avatar/        공용 아이템 조회, 장착 검증과 저장
├── chat/          채팅 모드별 전달 대상과 사용자별 전송 제한
├── question/      날짜별 질문 조회, 답변 소유자 확인과 저장
├── realtime/      WebSocket 연결, 메시지 분배, 접속 교체와 재연결 처리
└── global/        공통 설정과 오류 응답
```

## 도메인 내부 구성

아바타 코디를 예로 들면 다음과 같이 역할을 나눈다. 각 도메인에 필요한 계층만 둔다.

| 패키지 | 역할 |
| --- | --- |
| `avatar.controller` | HTTP 요청을 받아 인증된 사용자 ID와 요청 값을 서비스에 전달한다. |
| `avatar.dto` | 아이템 목록과 장착 요청·응답 형식을 정의한다. |
| `avatar.service` | 아이템과 슬롯 조합을 검증하고 세 슬롯을 한 트랜잭션에서 변경한다. |
| `avatar.entity` | 공용 아이템과 사용자별 장착 상태를 표현한다. |
| `avatar.repository` | PostgreSQL에서 아이템과 장착 상태를 조회하고 저장한다. |

스키마 변경과 초기 아이템 등록은 `server/src/main/resources/db/migration/`의 Flyway 마이그레이션으로 관리한다. 저장이 커밋되면 `realtime`을 통해 같은 항구에 `EQUIPMENT_CHANGED`를 전달한다. 저장에 실패하면 기존 착용 상태를 유지한다.

- `AvatarEquipmentService.getEquipment(playerId)`는 DB에서 사용자별 장착 상태를 읽어 공용 `Equipment` DTO로 반환한다. `getAppearance(playerId)`는 기본 아바타와 장착 상태를 일관된 DB 스냅샷에서 함께 조회한다. HTTP 초기 입장과 WebSocket 입장·재접속에서 외형 조회를 사용하고 `HarborPlayer`도 기본 아바타 ID 및 `Equipment`를 포함한다.
- `AvatarEquipmentService.saveEquipment`는 사용자 행을 쓰기 잠금으로 획득하고 세 슬롯을 한 트랜잭션에서 검증·저장한다. `TransactionTemplate`의 트랜잭션 완료 및 DB 연결 반환 후 `AvatarEquipmentSaved` 이벤트를 발행한다.
- `HarborWebSocketHandler`는 `AvatarEquipmentSaved`를 받으면 기존 플레이어 상태 잠금에서 커밋된 최신 코디를 읽어 활성 또는 재접속 유예 중인 아바타의 상태를 갱신하고 `HarborConnection`의 기존 전송 대기열을 통해 같은 항구에 `EQUIPMENT_CHANGED`를 전달한다. 해당 아바타가 없는 경우 다음 입장 시 저장된 코디를 읽는다.

### 기본 아바타 선택과 변경 (P4 확장)

`users.avatar_id`에 기본 아바타 선택을 저장하고 기존 사용자 행의 잠금으로 아바타와 장착 슬롯 변경을 한 트랜잭션에서 처리한다. `avatar`는 외형 조회·저장 API 및 허용 ID 검증을 제공하며 `auth`는 기존 세션을 사용한다. `harbor`와 `realtime`은 선택이 있는 사용자에게 입장을 허용하고, 스냅샷 및 변경 이벤트에 해당 ID와 장착 슬롯을 포함한다. 커밋 이후 기존 이벤트 처리에서 가장 최신 외형을 조회하여 활성·유예 중인 플레이어에 적용한다. [서버 완료 기록](plans/completed/p4-avatar-selection.md)

## 공용 맵과 실시간 상태 구현

- 서버 Gradle의 `processResources`가 `shared/maps/harbor.json`을 클래스패스의 `maps/harbor.json`으로 포함한다. `HarborMap`은 애플리케이션 시작 시 해당 원본을 읽고 맵 크기, 레이어 위치, 충돌 사각형과 시작점의 유효성을 검사한다. `HarborEntryController`는 대표 시작점을 반환하고 실시간 입장과 이동 검증도 같은 맵 모델을 사용한다.
- `HarborPlayer`는 응답에 포함되는 위치·방향·이동·코디 상태와 주변 거리 계산을, `MovementBudget`은 연결별 순번과 서버 시간에 따른 이동 허용량을 관리한다.
- `HarborWebSocketHandler`는 기존 인증된 로그인과 내부 사용자 ID로 항구 상태 및 활성 연결을 관리한다. 상태 변경과 해당 이벤트의 전송 대기열 등록은 같은 잠금에서 처리한다. `HarborConnection`은 연결별 전송 대기열과 가상 스레드를 사용해 메시지를 순서대로 전달한다. 대기열은 128개까지 유지하며 내장 Tomcat의 전송 제한 시간은 2초로 설정한다.
- P5의 `ChatChannel`과 `ChatRateLimiter`는 채팅 모드와 내부 사용자 ID별 최근 허용 시각을 관리한다. `HarborWebSocketHandler`는 채널·본문·요청 ID를 검증하고 같은 잠금 아래에서 전송 제한과 수신자를 판정한다. 발신자용 에코와 나머지 수신자용 메시지를 기존 대기열에 등록한다. 최대 5개의 허용 시각을 사용자별로 관리하며 10초가 지난 기록은 이후 채팅 처리에서 제거한다. 제한 기록은 연결 교체와 재입장 이후에도 10초 윈도우 동안 사용하며 서버 종료 시 정리한다.
- 로그인 만료와 유예 종료는 같은 서버 시계를 사용하는 별도의 Spring 스케줄러로 관리한다. 로그인 종료 통지는 유예 중에도 유지한다. 같은 연결에 대한 이전 콜백과 예약 작업은 현재 소유 상태를 확인한 뒤 반영한다. 세션 종료 알림을 보낼 때에는 기존 로그인 무효화 전에 해당 소켓 전송을 제한 시간 동안 기다린다.

## 실시간 처리 흐름

1. **인증과 입장** — `auth`가 발급한 세션을 HTTP와 WebSocket에서 함께 사용한다. `realtime`은 연결의 사용자와 허용 출처를 확인한다. `harbor`가 시작 좌표를 배정하면 현재 접속자와 저장된 코디를 포함해 스냅샷을 보낸다.
2. **이동** — `realtime`이 현재 활성 연결의 `MOVE`를 전달한다. `harbor`는 순번과 이동 속도, 공용 맵의 충돌 영역을 확인한다. 허용한 이동은 다른 접속자에게 전달하고, 거부한 이동은 발신자에게 마지막 허용 위치를 보낸다.
3. **교류** — 손인사와 말풍선은 `harbor`가 관리하는 위치에서 주변 8타일 이내의 사용자를 찾는다. `chat`은 두 채팅 모드의 전송 횟수를 합산해 제한하고, 전체 채팅은 같은 항구에 전달한다.
4. **재접속과 퇴장** — 명시적 퇴장 없이 연결이 끊기면 서버가 종료를 감지한 때부터 5초 동안 위치를 유지하며 이동 상태는 정지로 바꾼다. 같은 계정의 새 연결이 기존 연결을 교체하면 이전 연결의 종료 처리나 유예 타이머가 새 아바타를 제거하지 않도록 활성 연결을 다시 확인한다. 명시적 퇴장과 로그아웃은 즉시 처리한다.

## 상태의 저장 위치

| 위치 | 관리 대상 |
| --- | --- |
| Spring 메모리 | 세션, 활성 연결, 재접속 유예, 아바타 위치, 채팅 전송 제한 |
| PostgreSQL | 사용자, 기본 아바타 ID, 공용 아이템, 장착 상태, 날짜별 질문과 답변 |
| 서버 빌드 리소스 | [공용 맵](../architecture.md#공용-데이터)에서 읽는 시작 칸, 충돌 영역과 좌표 기준 |

서버가 재시작되면 다시 로그인해 부두에서 시작하고 저장된 코디를 복원한다. 채팅 기록은 브라우저가 접속 중에만 관리한다.

[API와 실시간 통신 명세](api.md) · [데이터베이스 설계](erd.md) · [배포 계획](../deployment.md)
