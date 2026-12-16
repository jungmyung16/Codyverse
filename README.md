# 코디버스 (Codyverse)

코디세이 교육생이 디스코드로 로그인해 2D 항구 마을을 걷고 동료와 교류하는 PC 웹 프로젝트다. 첫 배포 목표는 부두에서 광장까지 혼자 산책하는 것이다. 이후 실시간 이동과 채팅, 아바타 코디, 시간대별 조명, 오늘의 질문 게시판을 추가한다.

## 저장소 구성

| 위치 | 관리 대상 |
| --- | --- |
| [client/](client/) | React·Phaser·TypeScript 웹과 게임 에셋 |
| [server/](server/) | Java 25·Spring Boot 서버와 PostgreSQL 마이그레이션 |
| [shared/maps/](shared/maps/) | 클라이언트와 서버가 함께 읽는 Tiled 맵 |
| [shared/contracts/](shared/contracts/) | 추후 도입할 HTTP·WebSocket 스키마 |
| [infra/](infra/) | Nginx 설정, 배포와 백업 스크립트 |
| [.github/workflows/](.github/workflows/) | GitHub Actions 워크플로 |
| [docs/](docs/) | 기획, 설계, 작업 범위와 완료 기준 |

웹과 서버는 각각 `client/`와 `server/`를 작업 디렉터리로 사용한다. 공용 맵이 두 배포물에 포함되므로 저장소 전체를 함께 준비한다.

## 개발 문서

- [Git 협업 가이드](docs/git-workflow.md)에서 이슈 생성, 브랜치 이름, 로컬 작업, PR 리뷰와 병합 절차를 확인한다.
- 해커톤 시연 범위와 완료 기준은 [제품 요구사항](docs/prd.md)과 [작업 분해 구조](docs/wbs.md)에서 확인한다.
- 구현을 시작할 때 [시스템 구조](docs/architecture.md), [클라이언트 설계](docs/client/architecture.md), [서버 설계](docs/server/architecture.md)를 참고한다.
- 연동 규칙은 [API 명세](docs/server/api.md), 데이터 저장 규칙은 [ERD](docs/server/erd.md), 운영 환경은 [배포 계획](docs/deployment.md)에서 확인한다.
