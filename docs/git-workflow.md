# 코디버스 Git 협업 가이드

**이슈 생성 → 작업 브랜치 생성 → 로컬 작업 → 작업 PR 승인 → `develop` 통합 → 배포 범위 검증 → 배포 PR 승인 → `main` 병합**

## 브랜치 역할과 최초 설정

| 브랜치 | 역할 | 병합 대상과 방식 |
| --- | --- | --- |
| `develop` | GitHub 기본 브랜치. 리뷰가 끝난 작업을 모아 클라이언트와 서버를 함께 확인한다. | 배포할 때 `main`으로 PR을 열고 **Create a merge commit**을 선택한다. |
| `main` | 운영 배포의 기준이 되는 버전을 관리한다. | 운영 긴급 수정이 있으면 `develop`에도 반영한다. |
| `feat/chat/42` 등 작업 브랜치 | 최신 `develop`에서 이슈별로 만든다. | `develop`으로 PR을 열고 **Squash and merge** 후 작업 브랜치를 삭제한다. |
| `hotfix/*` | 운영 장애를 해결하기 위해 `main`에서 만든다. | `main`으로 PR을 열고 배포한 뒤 수정 내용을 `develop`에 병합한다. |

저장소 관리자가 처음 한 번 설정한다.

1. `develop`이 없으면 최신 `main`에서 만든다. GitHub 저장소의 **Settings → General → Default branch**에서 `develop`을 선택한다. 이렇게 하면 일반 PR의 기본 대상과 이슈 자동 종료 기준이 `develop`이 된다.
2. 작업 PR과 배포 PR에 쓸 **Allow squash merging**과 **Allow merge commits**를 활성화한다. `main`과 `develop`은 계속 유지하고 두 브랜치의 변경은 동료 한 명 이상이 승인한 PR로 반영한다.
3. Cloudflare와 서버의 운영 배포 기준을 `main`으로 지정한다. [배포 계획](deployment.md#운영-배포-기준)

아래 예시는 전체 채팅 입력창을 추가하는 이슈 `#42`를 기준으로 한다.

## 브랜치를 나누는 기준

| 상황 | 이슈와 브랜치 구성 |
| --- | --- |
| 한 사람이 한 기능을 맡는다 | `#42`에서 `feat/chat/42`를 만든다. |
| 두 사람이 화면과 서버를 각각 구현한다 | 화면은 `feat/chat-ui/51`, 서버는 `feat/chat-server/52`로 나눈다. 각 이슈에 상대 이슈 번호와 합의한 메시지 형식을 적는다. |
| 클라이언트와 서버를 함께 바꿔야 기능이 동작한다 | 하나의 이슈와 PR에 연관된 변경을 담는다. 예를 들어 공용 맵의 시작 좌표 형식을 바꾸면 양쪽의 읽기 코드와 문서를 함께 수정한다. |
| 작업 중 별개의 버그를 발견한다 | 새 이슈를 만들고 `develop`에서 `fix/chat-focus/53`을 만든다. |

클라이언트와 서버 담당자가 따로 작업할 때는 [API 명세](server/api.md)를 기준으로 입출력과 병합 순서를 먼저 맞춘다. 각 PR을 병합한 뒤에도 `develop`의 기존 기능이 동작하는지 확인한다.

## 브랜치 이름

`<접두사>/<작업 주제>/<이슈 번호>` 형식으로 쓴다. 주제는 영문 소문자로 적고 여러 단어는 하이픈으로 연결한다. 마지막에는 `#`을 뺀 숫자만 쓴다.

| 접두사 | 용도 | 예시 |
| --- | --- | --- |
| `feat` | 새 기능 추가 | `feat/chat/42` |
| `fix` | 잘못된 동작 수정 | `fix/chat-focus/53` |
| `hotfix` | 운영 중 즉시 복구가 필요한 장애 수정 | `hotfix/discord-login/61` |
| `refactor` | 기존 동작을 유지하며 코드 구조 개선 | `refactor/avatar-state/54` |
| `perf` | 성능 개선 | `perf/player-rendering/55` |
| `test` | 테스트 추가·수정 | `test/harbor-entry/56` |
| `docs` | 기획서, 명세, 가이드 수정 | `docs/git-workflow/57` |
| `style` | 코드 서식과 공백 정리 | `style/formatting/58` |
| `ci` | 자동 검증과 배포 워크플로 수정 | `ci/client-build/59` |
| `chore` | 의존성, 개발 환경, 저장소 설정 정리 | `chore/editor-config/60` |

한 작업에 여러 종류의 변경이 있으면 이슈의 주된 목적에 맞춰 접두사를 고른다. 기능을 추가하면서 테스트와 명세를 함께 수정하면 `feat`를 쓴다.

## 1. GitHub에서 이슈 만들기

저장소의 **Issues → New issue**에서 작업에 맞는 양식을 선택한다. 담당자를 지정하고, 관련 [WBS](wbs.md) 번호와 완료 기준을 적는다.

기능 이슈 제목에는 작업 영역과 유형을 함께 적는다. `[client] feat: 제목`, `[server] refactor: 제목`, `[client] chore: 제목`처럼 작성한다.

| 항목 | 작성 예시 |
| --- | --- |
| 제목 | [client] feat: 항구 전체 채팅 입력창 추가 |
| 목표 | 항구에 접속한 교육생이 한글 메시지를 보낼 수 있다. |
| 작업 범위 | 클라이언트 1.6.1, 채팅 입력과 전송 처리 |
| 완료 기준 | 한글 조합 중에는 전송되지 않고, 조합이 끝난 뒤 Enter를 누르면 한 번만 전송된다. |

## 2. 이슈에서 브랜치 만들기

1. 생성한 이슈 `#42`의 오른쪽 **Development → Create a branch**를 선택한다.
2. 저장소와 기준 브랜치 `develop`을 확인하고 브랜치 이름을 `feat/chat/42`로 입력한다.
3. **Create branch**를 누르고 이슈의 **Development**에 작업 브랜치가 표시되는지 확인한다.

## 3. 로컬에서 작업하기

저장소를 이미 복제했고 원격 저장소 이름이 `origin`인 경우의 명령이다. 예시의 브랜치 이름과 파일 경로는 본인 작업에 맞게 바꾼다.

```bash
git status
git fetch origin
git switch --track origin/feat/chat/42
```

처음 가져올 때 `--track`을 사용하면 원격 브랜치와 연결된 로컬 브랜치가 만들어진다. 이미 가져온 브랜치로 돌아갈 때는 `git switch feat/chat/42`를 사용한다.

작업 후 변경 내용을 확인하고 이번 이슈에 해당하는 파일만 커밋한다. 다음은 채팅 기능 폴더를 추가한 경우다.

```bash
git status
git add -- client/src/features/chat/
git diff --staged
git commit -m "feat(chat): 전체 채팅 입력창 추가"
git push origin feat/chat/42
```

## 4. PR 작성하기

GitHub에서 **Compare & pull request**를 선택한다. 병합 대상인 **base**는 `develop`, 작업 브랜치인 **compare**는 `feat/chat/42`로 지정한다. [PR 양식](../.github/pull_request_template.md)에 맞춰 작성하고 동료 한 명에게 리뷰를 요청한다.

**PR 제목 예시** — `[기능] 전체 채팅 입력창 추가 (#42)`

```markdown
## 관련 이슈

Closes #42

## 변경 내용

전체 채팅 입력창을 추가하고 한글 조합 중에는 Enter로 메시지가 전송되지 않게 처리했습니다.

## 확인 방법과 결과

두 브라우저로 항구에 접속했습니다. 한쪽에서 한글 조합을 마치고 Enter를 누르자
양쪽 채팅창에 메시지가 한 번씩 표시됐습니다.

## 리뷰 시 참고할 사항

채팅 입력 중 WASD 키가 아바타 이동으로 전달되는지도 확인해 주세요.
```

결과는 직접 확인한 내용으로 바꾼다. 완료할 이슈에는 `Closes #42`를 쓰고, 참고용 이슈는 `#52`처럼 번호만 적는다. GitHub의 이슈 종료 키워드는 기본 브랜치로 향하는 PR에 적용된다. 기본 브랜치를 `develop`으로 바꾸면 작업 PR을 병합할 때 이슈가 닫힌다. 운영 반영 여부는 배포 PR에서 확인한다.

## 5. 작업 PR 리뷰와 develop 병합

1. 리뷰어는 이슈의 완료 기준과 변경 범위를 확인한다. 수정이 필요하면 **Request changes**, 병합에 동의하면 **Approve**를 선택한다.
2. 작성자는 피드백을 같은 브랜치에 커밋하고 푸시한 뒤 다시 리뷰를 요청한다. 기존 PR에 변경 사항이 반영된다.
3. 충돌이 있으면 작업 브랜치에서 `git fetch origin`과 `git merge origin/develop`을 차례로 실행한다. 충돌한 파일을 정리하고 다시 확인한 뒤 커밋하고 푸시한다.
4. 작성자는 최종 변경에 동료 한 명의 승인을 받고 필수 검사가 통과하면 **Squash and merge**로 `develop`에 병합한다. 이슈 번호가 포함된 PR 제목을 병합 커밋 제목으로 사용한다.
5. 이슈가 닫혔는지 확인하고 **Delete branch**로 원격 작업 브랜치를 정리한다. 로컬에서는 아래 명령으로 `develop`을 최신 상태로 맞춘다. 처음 가져올 때는 `git switch develop` 자리에 `git switch --track origin/develop`을 사용한다.

```bash
git fetch --prune origin
git switch develop
git pull --ff-only origin develop
```

## 6. develop에서 main으로 배포하기

팀이 공개할 기능 묶음을 정하고, `develop`에서 그 기능을 처음부터 끝까지 사용할 수 있으면 배포 PR을 연다. 다음은 코디버스의 배포 시점 예시다.

| 배포 시점 | 병합 전에 확인할 흐름 |
| --- | --- |
| 첫 산책 버전 | 디스코드 멤버가 로그인하고 부두에서 광장까지 걸어간다. 비멤버는 입장이 제한된다. |
| 실시간 교류 버전 | 두 브라우저에서 상대의 입장과 이동, 손인사와 채팅이 보이고 연결이 끊겼을 때 복귀할 수 있다. |
| 해커톤 시연 버전 | 코디 저장과 재접속, 조명, 게시판 답변 공유를 확인하고 [통합 검증](deployment.md#통합-검증)을 마친다. |

1. 배포 담당자가 **base `main` ← compare `develop`**으로 PR을 연다. 제목은 `[배포] 디스코드 로그인과 항구 산책`처럼 작성한다. 본문에 포함한 작업 PR, 검증 결과, 환경 변수·DB 변경과 배포 순서를 적는다.
2. **Files changed**에서 이번에 공개할 변경만 포함됐는지 확인한다. 미완성 기능이나 배포를 막는 오류가 있으면 `develop`에서 해결하고 다시 확인한다. 검증 중 새 커밋이 들어오면 변경된 범위를 다시 검증하고 승인을 받는다.
3. 동료 한 명 이상이 승인하고 필수 검사가 통과하면 **Create a merge commit**으로 병합한다. 장기 브랜치 사이의 병합 이력이 남아 다음 배포에서 이미 반영한 커밋을 구분할 수 있다. `develop`은 다음 작업에도 사용한다.
4. 병합된 `main` 커밋을 기준으로 [배포 순서](deployment.md#배포-순서)를 따른다. 운영 주소에서 로그인과 이번 배포의 핵심 동작을 확인하고 결과를 배포 PR에 남긴다.

## 7. 운영 긴급 수정

운영 로그인이 막히는 등 다음 정기 배포까지 기다리기 어려운 장애에 사용한다.

1. 이슈에서 기준 브랜치를 `main`으로 선택해 `hotfix/discord-login/61`을 만든다.
2. 수정 후 **base `main` ← compare `hotfix/discord-login/61`** PR을 열고 본문에 `#61`을 적는다. 동료 승인 후 병합하고 운영에서 복구를 확인한다.
3. **base `develop` ← compare `main`** PR을 열어 `Closes #61`을 적고, 리뷰 후 **Create a merge commit**으로 병합한다. 다음 배포에도 수정이 포함되는지 확인하고 긴급 수정 브랜치를 정리한다.

## 참고 자료

- [GitHub 기본 브랜치 변경](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-branches-in-your-repository/changing-the-default-branch)
- [GitHub에서 이슈에 연결된 브랜치 만들기](https://docs.github.com/en/issues/tracking-your-work-with-issues/using-issues/creating-a-branch-for-an-issue)
- [PR과 이슈 연결 및 자동 종료](https://docs.github.com/en/issues/tracking-your-work-with-issues/using-issues/linking-a-pull-request-to-an-issue)
- [GitHub의 PR 병합 방식](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/configuring-pull-request-merges/about-merge-methods-on-github)
