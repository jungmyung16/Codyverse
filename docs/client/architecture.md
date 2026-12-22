# 클라이언트 설계

하나의 Vite 프로젝트에서 React가 입장 화면과 항구 위에 뜨는 창을, Phaser가 항구 장면과 아바타를 관리한다. 아래는 `client/` 기준의 권장 구조다. 각 기능을 구현할 때 필요한 파일을 추가한다.

## 디렉터리와 책임

```text
client/
├── public/game-assets/       타일셋, 캐릭터, 아이템, 이펙트, 소리
├── src/
│   ├── main.tsx              React 시작점
│   ├── App.tsx               페이지와 로그인 상태에 따른 전환
│   ├── pages/                입장 화면과 항구 화면 구성
│   ├── components/           공통 버튼, 패널, 안내
│   ├── features/             auth, avatar, chat, question별 UI와 상태
│   ├── api/                  HTTP 요청, 세션, CSRF, 오류 처리
│   ├── network/              WebSocket 연결, 재접속, 메시지 분배
│   └── game/
│       ├── scenes/           BootScene, PreloadScene, HarborScene
│       ├── entities/         Player, RemotePlayer
│       ├── systems/          이동, 조명, 장착 아이템 렌더링
│       └── events/           React와 Phaser 사이의 이벤트 전달
├── package.json
├── vite.config.ts
├── tsconfig.json
└── wrangler.jsonc
```

## 항구 입장과 연결 수명

세션 확인 후 `HarborPage.tsx`에서 `PhaserGame.tsx`를 마운트하고 Phaser를 비동기로 불러온다. P1의 `HarborScene.ts`는 공용 항구 맵과 그래픽을 읽고 대표 시작 좌표에 아바타를 배치한다. `Player.ts`는 방향별 애니메이션과 발 중앙 좌표를, `MovementInput.ts`는 이동 키와 포커스 상태를, `harborCollision.ts`는 맵 경계와 충돌 사각형 검사를 담당한다. 첫 렌더 완료 후 조작을 활성화한다. 로그아웃 요청 중에는 장면을 유지하면서 이동 입력을 잠그고 인증 화면으로 돌아갈 때 입력 이벤트와 Phaser 인스턴스를 정리한다.

1. React에서 세션을 확인하고 항구 화면을 열 때 Phaser 인스턴스를 한 번 생성한다. 현재는 `HarborScene`의 `preload`에서 공용 맵과 그래픽 리소스를 로드하고 `create`에서 타일 레이어·오브젝트와 플레이어를 생성한다.
2. 초기 산책 배포에서는 HTTP 입장 응답을 사용한다. 실시간 배포에서는 `network/`가 항구 연결 하나를 열고 첫 `HARBOR_SNAPSHOT`을 받는다. 두 단계 모두 `mapId`에 맞는 맵과 시작 좌표가 준비되면 `HarborScene`에서 부두를 확대하고 조작을 시작한다.
3. 연결이 끊기면 같은 세션으로 다시 연결하고 새 스냅샷으로 아바타 목록과 위치를 맞춘다. 서버가 5초 유예 시간에 따라 복귀 위치를 정한다. `SESSION_REPLACED`와 `SESSION_EXPIRED`를 받으면 자동 재접속을 중지한다.
4. 아이템 창이나 게시판을 열어도 항구 장면과 연결을 유지한다. 항구를 떠날 때는 재접속 예약을 취소하고 연결, 이벤트 구독과 Phaser 인스턴스를 정리한다.

## 화면과 게임의 상태 관리

| 기능 | React | Phaser |
| --- | --- | --- |
| 이동과 입력 | 텍스트 입력이나 패널이 키보드를 사용할 때 게임 입력을 잠근다. | 이동을 멈추고 마지막 좌표를 전송한다. 다른 아바타의 이동은 계속 그린다. |
| 아바타 코디 | 아이템 목록과 미리보기 선택을 관리하고 적용 시 세 슬롯을 함께 저장한다. | 미리보기와 실제 착용 상태를 구분하고, 저장된 코디를 방향과 애니메이션 프레임에 맞춰 그린다. |
| 채팅 | 전송 모드와 한글 입력, 전체 채팅 목록을 관리한다. | 말풍선과 손인사를 해당 아바타 위에 표시한다. |
| 게시판 | 오늘 질문을 조회하고 답변 등록·수정·삭제를 처리한다. | 게시판 접근 범위를 판단하고 상호작용 키를 누르면 열기 요청을 보낸다. |

`HarborPage.tsx`는 현재 열린 패널을 관리한다. React는 `PhaserGame.tsx`를 통해 표시 이름과 이동 허용 상태를 `HarborScene`에 전달하고, Phaser는 게시판 접근 여부와 E키 상호작용 요청을 콜백으로 보낸다. 장면 인스턴스는 유지하고 상태만 갱신한다. `HarborPanel.tsx`의 게시판·아이템 패널을 닫거나 Esc를 누르면 같은 위치에서 이동을 다시 시작한다. P4의 `EquipmentPanel.tsx`는 서버 아이템 목록과 편집 상태를 관리하며 `AvatarPreview.tsx`에서 방향별 착용을 표시한다. 실제 질문 데이터는 P8에서 연결한다. 이동 중 매 프레임 바뀌는 위치는 Phaser가 관리한다. 실시간 연동에서는 `network/`가 서버 메시지를 한 번 받아 종류별로 전달한다. 예를 들어 `CHAT_MESSAGE`의 `GLOBAL`은 React 채팅 목록으로, `BUBBLE`은 Phaser 말풍선으로 보낸다.

P4에서는 `api/avatar.ts`가 목록 조회와 CSRF를 포함한 세 슬롯의 저장 요청을 담당한다. `HarborPage.tsx`는 서버에서 확인한 착용 상태를 보유하고 성공 응답을 `PhaserGame.tsx`와 `HarborScene.ts`를 통해 `Player`에 전달한다. `AvatarAppearance`는 아바타 발 좌표와 애니메이션 프레임을 기준으로 하나의 깊이에서 몸체와 착용 레이어를 합성한다. 월드와 미리보기는 `avatarEquipment.ts`의 배치 계산을 공유한다. 몸체와 아이템 시트·아이콘은 `public/game-assets/`, JSON 메타데이터는 `src/game/assets/`에 두어 앱 번들에 포함한다. 현재 P4의 단독 작업 브랜치는 HTTP 초기 입장 응답에서 착용 정보를 확인하며 P3 통합 후 스냅샷과 `EQUIPMENT_CHANGED`를 사용한다.

## 맵과 에셋

개발 서버와 배포 빌드는 [공용 맵](../architecture.md#공용-데이터)에서 같은 항구를 읽는다. `HarborScene.ts`는 Vite의 `?url` 가져오기를 사용해 `shared/maps/harbor.json`을 로드하며 `vite.config.ts`는 개발 중 공용 맵 디렉터리 접근을 허용한다. 타일셋과 스프라이트는 `public/game-assets/`에 두고, 아이템 API의 ID를 해당 스프라이트에 연결한다. 맵의 좌표는 아바타 발 중앙을 기준으로 처리한다. 이동 속도와 충돌 기준은 [초기 맵 설계](map-design.md)를 따른다.

[화면과 장면 흐름](screen-flow.md) · [초기 맵 설계](map-design.md) · [아트·UI](art-ui.md) · [API 명세](../server/api.md)
