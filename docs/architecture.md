# 시스템 구조

## 저장소와 구성 요소

하나의 저장소에서 웹과 서버를 관리하고 변경 경로에 따라 빌드·배포한다. React와 Phaser의 역할은 [클라이언트 설계](client/architecture.md), Spring Boot의 패키지와 상태 관리는 [서버 설계](server/architecture.md)에 정리한다.

| 위치 | 기술 | 역할 |
| --- | --- | --- |
| `client/` | React · Phaser · TypeScript · Vite | React는 입장 안내와 게시판을 맡는다. Phaser는 항구 맵, 아바타 이동과 머리 위 말풍선을 맡는다. |
| `server/` | Spring Boot · Java 25 | 디스코드 멤버 확인, 사용자 식별과 항구 입장, 실시간 위치·교류, 질문·답변을 맡는다. |
| `shared/` | Tiled JSON · 통신 스키마 | 양쪽 애플리케이션이 함께 사용하는 맵과 향후 자동 검증에 사용할 스키마를 관리한다. |
| `.github/workflows/` | GitHub Actions (예정) | PR에서 변경 범위를 검증하고 `main` 병합 후 운영 배포를 순서대로 실행한다. |
| `infra/nginx/` | Nginx | 공개 API 도메인의 HTTPS 요청과 WebSocket 연결을 받아 Spring으로 전달한다. |
| `infra/deploy/`, `infra/backup/` | 운영 스크립트 (예정) | 서버 교체·복귀와 정기·배포 직전 백업을 담당한다. |
| SJNoDE 서울 VPS 1대 (이전 예정) | Nginx · Spring Boot · PostgreSQL | Spring은 내부 연결로 DB에 접근한다. 사용자 기록, 아바타와 코디, 오늘의 질문과 답변을 저장하고 Flyway로 스키마를 관리한다. |
| Cloudflare R2 Standard (예정) | 비공개 백업 저장소 | VPS에서 암호화한 PostgreSQL 백업을 30일간 보관한다. |
| `docs/` | Markdown | 제품과 게임 기획, 공통 통신 요구사항, 배포, 기능 계획을 관리한다. |

## 공용 데이터

- **항구 맵** — Tiled에서 관리할 항구 맵은 `shared/maps/harbor.json` 한 곳에 둔다. 타일 크기, 충돌 영역, 대표 시작점과 분산 시작 칸을 같은 파일에 기록한다. 웹은 이 맵과 `client/public/game-assets/`의 그래픽을 함께 읽고, 서버는 입장과 이동 검증에 필요한 데이터를 읽는다. [초기 맵 설계](client/map-design.md)
- **빌드와 배포** — 웹과 서버 빌드에 같은 버전의 공용 맵을 포함한다. 배포 환경에서는 각자 빌드 결과물에서 읽는다. 충돌 영역이나 시작 좌표가 바뀌면 두 배포물을 함께 검증한다. [배포 계획](deployment.md#배포-단위)
- **통신 규격** — 요청과 응답, 실시간 이벤트의 기준은 [API 명세](server/api.md)다. OpenAPI나 JSON Schema로 자동 검증을 도입할 때 스키마를 `shared/contracts/`에 둔다.
- **아이템** — 서버가 Flyway로 공용 아이템을 등록하고 웹은 API로 받은 ID에 맞춰 스프라이트를 선택한다. [초기 아이템](server/erd.md#초기-아이템)

## 요청과 상태의 흐름
현재 API와 DB는 AWS EC2에서 운영한다. 아래는 SJNoDE 이전 후의 구성이다. 서버를 옮길 때 웹과 API의 공개 주소를 유지하고 API가 가리키는 IP만 변경한다.

운영 배포는 GitHub Actions가 담당한다. 웹은 Wrangler로 Cloudflare에 배포하고, 서버는 Cloudflare Tunnel과 Access를 통해 VPS에 접속해 교체한다. 웹과 서버를 함께 바꿀 때는 서버 검증이 끝난 뒤 웹을 공개한다. [이전 및 배포 순서](deployment.md#배포-순서)

```text
브라우저 ─┬─ HTTPS ──────→ Cloudflare Workers Static Assets
         └─ HTTPS·WSS ──→ SJNoDE VPS의 Nginx → Spring Boot ─┬─ PostgreSQL (내부 연결)
                                                        └─ Discord 멤버 확인

VPS의 백업 작업 → PostgreSQL 덤프 압축·암호화 → Cloudflare R2 비공개 버킷
```

- Vite와 Spring은 각 프로젝트에서 실행한다. 로컬 개발에서는 Vite 프록시를 통해 Spring의 HTTP 요청과 실시간 연결을 함께 확인할 수 있다.
- Spring Security가 사용자 동의를 받아 코디세이 디스코드 서버 멤버 여부를 확인한다. Spring에 로그인 세션을 보관하고 브라우저는 세션 ID를 쿠키로 유지한다. 세션은 마지막 활동 후 8시간과 로그인 후 24시간 중 먼저 도달하는 시점에 만료된다. REST 요청과 실시간 연결은 같은 세션을 사용한다. [API 명세](server/api.md#디스코드-로그인과-세션)
- 최초 배포에서 Spring은 HTTP로 맵 식별자와 기본 부두 좌표를 제공한다. 실시간 배포에서는 Spring이 접속 상태, 아바타 좌표와 활성 연결을 메모리에 관리하고 WebSocket + JSON으로 공유한다. Phaser는 로컬 이동을 즉시 그리고, 다른 접속자는 서버가 확인한 좌표를 기준으로 그린다. [실시간 연결과 입장](server/api.md#websocket-연결과-입장)
- PostgreSQL에 사용자 정보, 공용 아이템, 아바타 착용 상태, 오늘의 질문과 답변을 보관한다. Flyway로 스키마와 초기 아이템을 관리한다. [ERD](server/erd.md)
- Phaser는 한국 시간 기준으로 낮·노을·밤의 조명을 적용한다. 실제 날씨 연동은 후속 범위다. [아트·UI 기획](client/art-ui.md#시간대별-조명)

배포, 백업·복구와 동시 접속 검증은 [배포 계획](deployment.md)을 따른다.
