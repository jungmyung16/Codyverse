# 코디버스 배포 계획

목표는 React·Phaser로 만든 2D 항구 마을을 PC 웹에 공개하고 동시 접속 50명에서 입장과 실시간 교류를 검증하는 것이다. 첫 배포는 디스코드 로그인과 혼자 산책이 가능한 단계에서 진행한다.

## 운영 배포 기준

GitHub 기본 브랜치는 `develop`으로 설정해 작업 PR을 통합한다. 공개할 기능을 검증한 뒤 `develop`에서 `main`으로 배포 PR을 열고, 동료 승인 후 병합한 `main` 커밋을 운영 버전으로 사용한다. [배포 시점과 병합 절차](git-workflow.md#6-develop에서-main으로-배포하기)

Cloudflare Workers Builds의 **Production branch**는 `main`으로 지정한다. EC2에 배포하는 서버도 같은 `main` 커밋을 기준으로 준비한다. 배포 후 공개 주소에서 로그인과 이번에 변경한 기능을 확인한다. [Cloudflare 빌드 설정](https://developers.cloudflare.com/workers/ci-cd/builds/configuration/)

## 배포 단위

| 대상 | 배포 위치 | 역할 |
| --- | --- | --- |
| `client/` | Cloudflare Workers Static Assets | Vite 빌드 결과인 `client/dist/`를 제공한다. React 페이지, Phaser 코드, Tiled 맵과 스프라이트가 포함된다. |
| `infra/nginx/` | AWS 서울 리전 EC2 `t3.small` 1대 | Nginx가 API 도메인의 HTTPS 요청과 WSS 연결을 받아 Spring으로 전달한다. |
| `server/` | 같은 EC2 | Spring Boot가 디스코드 멤버 확인, 항구 입장·게시판 API와 실시간 통신을 처리한다. 접속 상태와 아바타 좌표는 메모리에 둔다. |
| PostgreSQL | 같은 EC2의 EBS | 사용자 기록, 아바타 착용 상태, 오늘의 질문과 답변을 저장한다. 같은 EC2의 Spring에서 내부 연결로 접근하고, 데이터베이스 스키마 변경은 Flyway로 관리한다. |
| PostgreSQL 백업 | AWS 서울 리전의 비공개 S3 버킷 | EC2에서 만든 `pg_dump` 백업 파일을 저장한다. 최근 30일분을 보관한다. |

웹과 서버의 빌드 환경에 저장소 전체를 준비한다. 각 빌드는 작업 디렉터리에서 `../shared/maps/`를 읽어 배포물에 포함한다. 공용 맵을 변경할 때는 같은 커밋에서 웹과 서버를 빌드하고, 두 환경에서 부두 입장 위치와 충돌 경계가 일치하는지 확인한다.

서버 배포 스크립트는 `infra/deploy/`, 백업 스크립트는 `infra/backup/`에 둔다. GitHub Actions를 도입할 때는 `.github/workflows/`에 검증 절차를 정의하고 공용 맵이 변경되면 웹과 서버를 모두 검증한다.

## 배포 순서

1. 로그인과 항구 맵의 기본 산책 동선이 준비되면 초기 배포를 시작한다. 서울 EC2에 PostgreSQL을 설치하고 데이터 디렉터리를 EBS에 둔다. Spring의 내부 DB 연결과 Flyway 적용을 확인하고 S3 자동 백업을 설정한다.
2. EC2에 Nginx를 구성하고 API 도메인에 HTTPS를 적용한다. 프론트와 API는 같은 기본 도메인의 하위 도메인으로 둔다. Discord Developer Portal에 API의 `/login/oauth2/code/discord` 주소를 운영 콜백으로 등록한다. 디스코드 앱 비밀값, 부트캠프 서버 ID와 DB 접속 정보는 Spring 운영 환경에서 관리한다. [Nginx HTTPS 설정](https://nginx.org/en/docs/http/configuring_https_servers.html)
3. Cloudflare Workers Builds에 비공개 GitHub 모노레포 접근을 허용하고 빌드 루트를 `client/`로 지정한다. 저장소 기준으로 `client/*`와 `shared/maps/*`를 변경 감시 경로에 포함한다. `client/wrangler.jsonc`에서 정적 파일 디렉터리를 `dist/`로 지정하고 React 화면 주소에서 새로고침을 지원하도록 SPA 라우팅을 설정한다. [Workers Builds 설정](https://developers.cloudflare.com/workers/ci-cd/builds/configuration/) · [변경 감시 경로](https://developers.cloudflare.com/workers/ci-cd/builds/build-watch-paths/) · [GitHub 연동](https://developers.cloudflare.com/workers/ci-cd/builds/git-integration/github-integration/) · [SPA 라우팅](https://developers.cloudflare.com/workers/static-assets/routing/single-page-application/)
4. 웹 빌드의 환경 변수 VITE_API_BASE_URL에 공개 HTTPS API 주소를 설정하고 Spring CORS에 인증 정보 포함 요청이 가능한 프론트 출처를 등록한다. 초기 배포에서 로그인 후 HTTP로 기본 부두 좌표를 받아 혼자 산책하는 흐름을 확인한다. 비멤버와 확인 실패 안내, 유효 기간 내 브라우저 재실행 시 세션 유지, 활동 시 쿠키 갱신, 비활성 8시간 및 로그인 후 24시간 만료도 확인한다. [인증과 세션](server/api.md#디스코드-로그인과-세션)
5. 실시간 배포에서 Nginx가 `/ws/harbor`의 업그레이드 요청을 Spring으로 전달하도록 설정하고, Spring에 WebSocket 허용 출처를 등록한다. 웹은 WSS 연결로 부두의 분산 입장 좌표와 접속자 목록을 받은 뒤 게임 조작을 시작한다. [실시간 연결과 입장](server/api.md#websocket-연결과-입장) · [Nginx WebSocket 설정](https://nginx.org/en/docs/http/websocket.html)

## 백업과 운영

- 매일 새벽 3시(한국 시간)에 EC2의 예약 작업으로 `pg_dump`를 실행한다. 성공한 백업 파일을 날짜별로 비공개 S3에 업로드하고, S3 수명 주기 규칙으로 30일이 지난 백업을 정리한다. 하루 넘게 새 백업이 없으면 EC2 밖에서 알림을 받도록 설정한다. [PostgreSQL 백업](https://www.postgresql.org/docs/current/backup-dump.html) · [S3 수명 주기](https://docs.aws.amazon.com/AmazonS3/latest/userguide/object-lifecycle-mgmt.html)
- 통합 시연 전에 S3의 백업을 별도 테스트 DB에 복원해 사용자 기록, 코디, 질문·답변 데이터를 확인한다. EC2와 DB 디스크를 잃으면 새 PostgreSQL에 마지막 성공 백업을 복원하고 Spring을 연결한다. 매일 백업이 성공했다면 장애 시점에 따라 최대 하루치 변경이 복원 범위에서 빠질 수 있다. [PostgreSQL 복원](https://www.postgresql.org/docs/current/backup-dump.html#BACKUP-DUMP-RESTORE)
- 초기에는 Spring·Nginx 로그와 EC2 지표를 확인한다. Prometheus 형식의 지표를 Grafana Alloy로 수집하고 Grafana Cloud에서 보는 구성은 후속 운영 항목으로 둔다.

## 통합 검증

- PC 브라우저 두 개에서 디스코드 로그인, 부두 분산 입장, 광장 이동, 손인사·채팅, 최초 기본 아바타 선택, 아이템 창의 기본 아바타 변경과 코디 저장, 상대 화면 반영 및 재접속을 검증한다. 한 사람이 등록한 게시판 답변을 다른 사람이 읽을 수 있는지 확인한다. 연결을 일부러 끊어 5초 안팎의 복귀 동작을 각각 확인한다.
- 동시 접속 50명이 부두에 입장한 뒤 광장에 모여 이동하고 채팅하는 상황을 10분간 유지한다. **의도하지 않은 연결 종료 0건**과 **이동 반영 시간의 95백분위 300ms 이내**를 목표로 한다. 이동 반영 시간은 발신 아바타의 이동 입력부터 관찰자 화면에 해당 이동이 보이기 시작할 때까지 측정한다. 연결 종료와 EC2 메모리·CPU 크레딧도 기록한다.
- 캐시가 없는 PC 브라우저에서 이미 기본 아바타를 선택한 계정은 디스코드 인증을 마치고 웹으로 돌아온 시점부터 아바타 조작이 가능할 때까지 측정한다. 미선택 계정은 기본 아바타 선택을 확정한 시점부터 측정한다. 목표는 **5초 이내**다. 맵, 타일셋, 스프라이트 로드도 함께 확인한다.
- 시연 전에 S3 백업을 별도 테스트 DB에 한 번 복원해 사용자 정보, 코디, 질문·답변 데이터를 확인한다.

## 월 운영비 추정

- 서울 `t3.small` 월 730시간, 공인 IPv4 1개, EBS gp3 20~30GB를 기준으로 EC2 구성은 월 약 $24~26이다. AWS 크레딧 적용 전이며 세금, 도메인과 추가 트래픽 요금은 제외한다. [서울 EC2 단가](https://instances.usage.ai/aws/ec2/region/ap-northeast-2) · [공인 IPv4 단가](https://aws.amazon.com/vpc/pricing/) · [서울 EBS 단가](https://pickx.kr/servers/provider/aws?region=seoul)
- S3 Standard에 백업 30일분을 보관할 경우 파일 하나가 100MB면 월 약 $0.08, 1GB면 월 약 $0.75다. 서울 EC2와 서울 S3가 직접 데이터를 주고받을 때 리전 내 전송 요금은 없다. [서울 S3 단가](https://cloudcostdb.com/aws/storage/object/standard/) · [AWS 리전 내 전송 요금](https://aws.amazon.com/about-aws/global-infrastructure/global-network/faqs/)
- Cloudflare 정적 파일 제공은 무료다. 배포 시 파일 한도를 확인한다. 신규 AWS 무료 계정 플랜은 최대 6개월 또는 크레딧 소진 시점까지 제공되므로, 장기 운영비는 크레딧 적용 전 금액으로 잡는다. [Cloudflare 과금과 한도](https://developers.cloudflare.com/workers/static-assets/billing-and-limitations/) · [AWS 프리티어 안내](https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/free-tier.html)

[시스템 구조](architecture.md) · [API 명세](server/api.md)
