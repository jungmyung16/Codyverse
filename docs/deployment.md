# 코디버스 배포 계획

코디버스는 웹을 Cloudflare에 유지하고, Spring Boot 서버와 PostgreSQL을 AWS EC2에서 SJNoDE 서울 VPS로 옮긴다. **서버 이전과 도메인 변경은 분리한다.**

| 구분 | 현재 상태 | 다음 작업 |
| --- | --- | --- |
| 웹 | Cloudflare Workers Static Assets에 수동 배포 | 같은 Worker에 GitHub Actions로 배포 |
| API와 DB | AWS EC2에 Spring Boot·PostgreSQL 수동 배포 | 최종 백업 복원 확인과 AWS 정리 후 SJNoDE에 복원하고 기존 API의 IP 변경 |
| 주소 | `https://codyverse.dpdns.org` · `https://api.codyverse.dpdns.org` | 두 주소 유지. ZZO는 추후 검토 |
| 백업과 자동화 | R2와 GitHub Actions 도입 예정 | 외부 백업·복원 확인 → AWS 정리 → VPS 구축·서비스 재개 → PR 검증과 운영 자동 배포 활성화 |

## 운영 배포 기준

GitHub 기본 브랜치는 `develop`으로 설정해 작업 PR을 통합한다. 공개할 기능을 검증한 뒤 `develop`에서 `main`으로 배포 PR을 열고, 동료 승인 후 병합한 `main` 커밋을 운영 버전으로 사용한다. [배포 시점과 병합 절차](git-workflow.md#6-develop에서-main으로-배포하기)

운영 배포는 GitHub Actions에서 관리한다. PR에서는 검증만 수행하고, `main` 병합 후에는 이전에 성공한 배포와 비교해 변경된 대상만 배포한다. Cloudflare Workers Builds의 운영 자동 배포가 켜져 있으면 전환 시 해제해 중복 배포를 막는다.

## 배포 단위

| 대상 | 배포 위치 | 역할 |
| --- | --- | --- |
| `client/` | Cloudflare Workers Static Assets | Vite 빌드 결과인 `client/dist/`를 제공한다. React 페이지, Phaser 코드, Tiled 맵과 스프라이트가 포함된다. |
| `infra/nginx/` | SJNoDE 서울 VPS 1대 | Nginx가 API의 HTTPS·WSS 연결을 받아 Spring으로 전달한다. |
| `server/` | 같은 VPS | Java 25에서 Spring Boot JAR를 실행한다. 접속 상태와 아바타 위치는 메모리에 둔다. |
| PostgreSQL | 같은 VPS의 로컬 디스크 | Spring은 내부 연결로 접근한다. 사용자·코디·게시판 데이터를 저장하고 스키마는 Flyway로 관리한다. |
| PostgreSQL 백업 | Cloudflare R2 Standard 비공개 버킷 | 정기 백업과 서버 배포 직전 백업을 30일간 보관한다. |

웹과 서버는 저장소 전체를 내려받아 각각 `client/`와 `server/`에서 빌드한다. 두 빌드 모두 `../shared/maps/harbor.json`을 읽는다.

| 변경한 경로 | 운영 배포 대상 |
| --- | --- |
| `client/**` | 웹 |
| `server/**` | 서버 |
| `shared/maps/**` | 같은 커밋에서 웹과 서버를 모두 빌드·배포하고 부두 입장 위치와 충돌 경계를 대조한다. |
| `.github/workflows/**`, `infra/**` | 영향받는 절차를 검증한다. 운영 설정을 반영할 때는 변경 대상과 복구 방법을 PR에 명시한다. |
| 문서만 변경 | 배포 생략 |

### 운영 주소와 접근 권한

- 웹은 [Wrangler 설정](../client/wrangler.jsonc)에 지정된 주소를 유지한다. 웹 빌드의 `VITE_API_BASE_URL`과 Spring의 `API_BASE_URL`에는 같은 공개 HTTPS API 주소를, `WEB_ORIGIN`에는 웹 출처를 사용한다. Discord 콜백은 `/login/oauth2/code/discord`를 유지하고 CORS와 WebSocket 허용 출처를 확인한다. [인증과 세션](server/api.md#디스코드-로그인과-세션)
- Nginx가 HTTPS 요청과 `/ws/harbor`의 WebSocket 업그레이드를 Spring에 전달한다. 웹은 WSS로 분산 입장 좌표와 접속자 목록을 받은 뒤 조작을 시작한다. [실시간 연결과 입장](server/api.md#websocket-연결과-입장) · [Nginx WebSocket 설정](https://nginx.org/en/docs/http/websocket.html)
- GitHub Actions는 Cloudflare Tunnel과 Access 서비스 토큰을 통해 배포 전용 SSH 계정으로 VPS에 접속한다. Workers 배포 토큰, Access 서비스 토큰과 SSH 개인 키는 `main` 배포 작업에만 제공한다. SSH 호스트 키를 미리 등록해 접속 대상을 검증한다. DB·Discord 비밀값과 R2 백업용 자격 증명은 서버에서 별도로 관리한다. [Cloudflare SSH 연결](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/use-cases/ssh/ssh-cloudflared-authentication/)
- **도메인은 추후 결정한다.** 후보인 ZZO를 도입하기로 하면 등록·갱신 조건과 외부 네임서버 권한을 확인한다. 새 도메인을 Cloudflare에서 활성화하고 Workers 사용자 지정 도메인, API DNS·인증서, 웹·서버 환경 변수, 디스코드 콜백과 허용 출처를 함께 변경한다. 로그인과 WSS를 검증한 뒤 기존 주소를 정리한다.

## 배포 순서

### EC2에서 SJNoDE로 이전

**AWS 정리를 마친 뒤 SJNoDE를 구축한다.** EC2 쓰기 중지부터 VPS 연동 확인까지 로그인·입장·저장이 중단된다. 점검 기간에 사용할 공지 채널과 다음 안내 시각을 정하고 기존 Worker를 유지한다. 이 기간에는 운영 버전을 고정한다.

1. **점검과 보존** — 배포·병합을 멈추고 EC2의 Spring과 DB에 쓰는 예약 작업을 중지한다. 실행 중이던 JAR와 체크섬, 구성 파일, 환경 변수와 DB 역할·권한을 AWS 밖에 안전하게 보관한다. 최종 DB 덤프를 암호화해 비공개 R2와 별도 보관 장소에 저장한다.
2. **삭제 전 복원 확인** — R2에서 최종본을 내려받아 복호화하고 AWS 외부의 격리된 빈 테스트 DB에 복원한다. 사용자·코디·게시판 데이터, Flyway 이력과 복원 시간을 기록한다. 복원이나 설정 확보에 실패하면 AWS 정리를 보류한다. 쓰기를 재개했다면 최종 백업과 복원 확인을 다시 수행한다.
3. **AWS 정리** — 기존 API DNS 값과 TTL을 기록한다. IP 반환 전에 이전 IP로 가는 DNS 레코드를 제거하고 캐시 만료를 확인한다. 코디버스 전용 EC2와 연결된 EBS·스냅샷·공인 IP 등 과금 항목을 대조하고 정리 결과를 기록한다. 다른 서비스와 공유하는 자원은 유지한다.
4. **VPS 구축과 복원** — SJNoDE 서울 VPS에 Ubuntu 24.04 LTS, Java 25, PostgreSQL 16, Nginx를 구성한다. DB 역할과 권한을 준비해 검증한 최종본을 빈 운영 DB에 복원한다. 기존 JAR를 systemd로 실행하고 내부 DB 접근, Flyway 이력과 저장 데이터를 대조한다.
5. **기존 주소로 재개** — 새 IP에 기존 API 호스트명을 지정해 HTTPS·WSS와 인증서 갱신 설정을 확인한다. Cloudflare에서 기존 `api` A 레코드를 VPS 공인 IPv4로 설정한다. 공개 주소에서 디스코드 로그인, 입장, 실시간 이동, 코디 저장과 재접속을 확인하고 점검을 종료한다. 웹 주소와 디스코드 콜백을 유지한다.
6. **삭제 후 장애 대응** — 점검을 유지하고 VPS의 설정·JAR·DB 상태를 확인한다. 최초 개통 전 복원이 실패하면 빈 DB에 검증한 최종본으로 재시도한다. 새 쓰기가 발생했다면 먼저 쓰기를 멈추고 신규 데이터를 별도로 보존·대조한 뒤 복구 시점을 결정한다. 복구 후 같은 공개 주소에서 다시 검증한다.

### GitHub Actions 자동 배포

SJNoDE에서 첫 수동 배포와 복원 검증을 마친 뒤 운영 자동 배포를 켠다. `.github/workflows/`에 검증·배포 절차를 정의하고 서버 교체와 백업 스크립트를 각각 `infra/deploy/`, `infra/backup/`에 둔다.

1. **[PR 검증](../.github/workflows/pr-checks.yml)** — `develop`·`main` 대상 PR에서 `client/` 변경은 Node.js 24로 `npm ci`, `npm run lint`, `npm run build`를 실행한다. `server/` 변경은 Java 25와 작업마다 새로 띄운 PostgreSQL 16으로 `./gradlew test bootJar`를 실행한다. 공용 맵이나 워크플로가 바뀌면 두 작업을 모두 실행한다. 이름이 바뀐 파일은 이전 경로도 확인하고, 변경 파일 목록이 3,000개에 이르면 양쪽을 모두 검증한다. PR에는 운영 인증 정보를 제공하지 않는다.
2. **배포 준비** — `main`에 병합된 커밋에서 배포 대상의 검증과 빌드를 다시 실행한다. 그때 만든 파일을 그대로 배포한다. 운영 배포는 웹과 서버에 같은 동시 실행 그룹을 사용해 한 번에 한 커밋씩 처리하고 진행 중인 배포를 취소하지 않는다. 웹과 서버의 마지막 성공 커밋을 각각 기록한다. 배포 실패나 대기 취소로 빠진 변경도 다음 배포에 포함한다. [GitHub 배포 동시 실행 관리](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/control-deployments)
3. **서버 교체** — 서버를 교체하기 직전에 VPS에서 DB를 백업하고 R2 업로드 성공을 확인한다. 실패하면 기존 서비스를 유지하고 웹을 포함한 배포를 중단한다. 이전 JAR를 보관하고 새 JAR의 체크섬을 검증한 뒤 교체하고 systemd로 Spring을 재시작한다.
4. **서버 확인** — 제한 시간 안에 서비스 기동, Flyway 적용 결과와 내부 DB 쿼리를 확인한다. 공개 주소로 세션 없이 `GET /api/session`을 호출해 `401`과 `SESSION_REQUIRED` 오류 코드를 확인한다. 이 요청은 HTTPS와 인증 처리 확인용이다. 실패하면 웹 배포를 중단하고 아래 복구 기준을 따른다.
5. **웹 배포** — 웹 변경이 있고 앞 단계가 성공하면 `client/`에서 `npx wrangler deploy`로 검증한 정적 파일을 배포한다. 웹만 변경한 경우에는 DB 백업과 서버 재시작을 생략한다. 공개 웹의 새 빌드와 API 응답을 확인하고 GitHub Actions에 대상별 커밋, 배포 버전과 성공·실패 결과를 남긴다. [Workers 배포](https://developers.cloudflare.com/workers/ci-cd/external-cicd/github-actions/)
6. **운영 확인** — 담당자가 공개 주소에서 로그인과 이번 변경 기능을 확인하고 배포 PR에 결과를 남긴다. 단일 서버를 재시작하면 메모리 세션과 WebSocket 연결이 끊기므로 사전에 공지하고 시연 중에는 서버 배포를 피한다.

### 배포 실패 시 복구

- 서버 교체 전에 스키마 변경 후에도 직전 JAR가 동작하는지 확인한다. 호환되는 경우 서버 검증에 실패하면 직전 JAR로 자동 복귀하고 동일한 검증을 반복한다. 호환되지 않는 변경은 자동 배포에서 제외하고 복원 절차와 점검 시간을 먼저 정한다.
- 웹 배포가 실패하면 기존 웹이 새 서버와 동작하는지 확인한다. 공개 후 검증에 실패하면 직전 정상 버전으로 되돌린다. 공용 맵 변경 시에는 웹과 서버 모두 이전 맵을 사용하도록 맞춘다. [Workers 버전 복귀](https://developers.cloudflare.com/workers/versions-and-deployments/rollbacks/)
- JAR 교체로 Flyway 변경이 취소되지는 않는다. DB 복원이 필요하면 쓰기를 중지하고 현재 데이터를 보존한 뒤 담당자가 복원 시점과 손실 범위를 확인하고 수동으로 진행한다.

## 백업과 운영

- **백업 시점** — VPS에서 매일 한국 시간 새벽 3시와 서버 배포 직전에 `pg_dump -Fc`로 PostgreSQL을 압축 백업한다. 파일명에 백업 종류와 시각을 넣는다. 정기 백업과 서버 교체가 겹치지 않도록 둘을 같은 잠금으로 보호한다.
- **보관** — VPS에서 공개 키로 덤프를 암호화하고 `rclone`으로 비공개 R2 Standard 버킷에 직접 전송한다. 업로드를 확인한 뒤 임시 파일을 정리한다. 버킷에 30일 만료 규칙을 적용하고 복호화용 개인 키는 VPS 밖에 보관한다. [PostgreSQL 백업](https://www.postgresql.org/docs/16/app-pgdump.html) · [R2 전송](https://developers.cloudflare.com/r2/examples/rclone/) · [R2 자동 삭제](https://developers.cloudflare.com/r2/buckets/object-lifecycles/)
- **장애 대응** — 작업이 실패하면 즉시 알린다. VPS의 예약 작업 자체가 멈춘 상황도 발견할 수 있도록 VPS 밖에서 하루 넘게 새 백업이 없으면 알림을 보낸다. 복구 시 마지막 정상 백업을 복호화하고 `pg_restore`로 빈 DB에 복원한다. 정기 백업이 매일 성공했다면 장애 시점에 따라 최대 하루치 변경을 잃을 수 있다. [PostgreSQL 복원](https://www.postgresql.org/docs/16/app-pgrestore.html)
- **운영 지표** — Spring·Nginx 로그와 VPS의 CPU, 메모리, 디스크 여유 공간, 월 송수신량 및 R2 사용량을 살핀다. Grafana Alloy를 통한 지표 수집과 Grafana Cloud 연동은 후속 범위다.

## 통합 검증

- [로그인과 세션](server/api.md#디스코드-로그인과-세션)에서 정한 비멤버·조회 실패 안내, 유효 기간 내 브라우저 재실행 시 세션 유지, 활동 시 쿠키 갱신, 비활성 8시간 및 로그인 후 24시간 만료를 확인한다. 로그인한 사용자가 `GET /api/harbor/entry`의 좌표로 입장해 혼자 광장까지 이동할 수 있는지 확인한다.
- PC 브라우저 두 개에서 디스코드 로그인, 부두 분산 입장, 광장 이동, 손인사·채팅, 최초 기본 아바타 선택, 아이템 창의 기본 아바타 변경과 코디 저장, 상대 화면 반영 및 재접속을 검증한다. 한 사람이 등록한 게시판 답변을 다른 사람이 읽을 수 있는지 확인한다. 연결을 일부러 끊어 5초 안팎의 복귀 동작을 각각 확인한다.
- 동시 접속 50명이 부두에 입장한 뒤 광장에 모여 이동하고 채팅하는 상황을 10분간 유지한다. **의도하지 않은 연결 종료 0건**과 **이동 반영 시간의 95백분위 300ms 이내**를 목표로 한다. 이동 반영 시간은 발신 아바타의 이동 입력부터 관찰자 화면에 해당 이동이 보이기 시작할 때까지 측정한다. 연결 종료 건수와 VPS의 CPU·메모리 사용률, 송수신량을 기록한다.
- 캐시가 없는 PC 브라우저에서 이미 기본 아바타를 선택한 계정은 디스코드 인증을 마치고 웹으로 돌아온 시점부터 아바타 조작이 가능할 때까지 측정한다. 미선택 계정은 기본 아바타 선택을 확정한 시점부터 측정한다. 목표는 **5초 이내**다. 맵, 타일셋, 스프라이트 로드도 함께 확인한다.
- 시연 전에 R2의 암호화된 백업을 별도 테스트 DB에 복원하고 사용자 정보·코디·게시판 데이터와 Flyway 이력을 대조한다. 복원에 사용한 백업 시각과 복구 소요 시간을 기록한다.

## 월 운영비 추정
- **서버** — 월 10달러 이내가 목표다. 이전 예산의 기준인 SJNoDE `t1.small` 구성은 2 vCPU·메모리 2GB·디스크 30GB·100Mbps·트래픽 500GB에 월 6,900원이다. 이전 직전에 재고와 최종 금액을 다시 확인한다. [서울 VPS 요금표](https://sjnode.kr/products/vps?lang=ko)
- **트래픽** — 송수신을 합산한다. 추가 트래픽 요금을 막기 위해 트래픽 초과 요금을 끈다. 한도에 도달하면 다음 이용 기간까지 5Mbps로 제한되므로 80% 알림을 받으면 남은 일수와 시연 일정을 확인한다. [트래픽 설정](https://sjnode.kr/guide/vps-traffic)
- **웹과 백업** — 정적 파일 요청은 무료다. R2 Standard의 계정당 무료 한도는 일별 최대 저장량의 월평균 10GB, A등급 요청 월 100만 건, B등급 요청 월 1,000만 건이다. 일일 백업 100MB × 30개는 약 3GB다. 배포 전 백업과 삭제 지연분도 포함해 사용량을 확인한다. R2 무료 한도를 초과하면 과금된다. GitHub Actions 사용량과 이전 중 AWS 비용도 확인한다. [정적 파일 요금](https://developers.cloudflare.com/workers/static-assets/billing-and-limitations/) · [R2 요금](https://developers.cloudflare.com/r2/pricing/) · [GitHub Actions 요금](https://docs.github.com/en/billing/concepts/product-billing/github-actions)

[시스템 구조](architecture.md) · [API 명세](server/api.md)
