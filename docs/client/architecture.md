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

세션 확인 후 `HarborPage.tsx`가 아이템·게시판 패널과 계정 안내를 관리하고 `PhaserGame.tsx`가 Phaser 인스턴스와 항구 연결의 수명을 관리한다. `network/harborConnection.ts`는 브라우저 WebSocket, 연결별 이동 순번, 재접속 및 스냅샷 수신 상태를 관리한다. `harborMessages.ts`는 API 명세의 접속자와 메시지 형식을 정의하고 수신 데이터를 검증한다.

1. 세션 확인 후 WebSocket 연결과 Phaser 에셋 로딩을 함께 시작한다. 로컬 개발에서는 Vite 프록시를 사용하고 운영에서는 API 호스트의 WSS 주소를 구성한다. HTTP 초기 산책 배포 확인은 P2에서 진행한다.
2. `HarborScene.ts`는 공용 맵을 불러오고 `HARBOR_SNAPSHOT`의 본인 좌표와 현재 접속자를 배치한다. 에셋과 스냅샷이 준비되고 첫 렌더를 마치면 입력을 허용한다. 장면 준비 전에 도착한 접속자 변경은 연결의 최신 상태에 반영한다.
3. `Player.ts`가 본인 이동·보정·아바타 표현을 처리하고 `RemotePlayer.ts`는 같은 표현을 활용해 상대 위치를 100ms에 걸쳐 보간한다. 이동 중 100ms마다 MOVE를 전송하며 멈출 때 즉시 최종 상태를 전송한다. F 키의 손인사는 서버의 WAVE 이벤트에 따라 재생한다.
4. 연결이 끊기면 본인 조작을 잠그고 같은 세션으로 다시 연결한다. 새 스냅샷으로 본인 위치와 상대 목록을 갱신한다. 서버가 5초 유예 시간에 따라 복귀 위치를 정한다. SESSION_REPLACED와 SESSION_EXPIRED 수신 시 자동 재접속을 중지한다.
5. 아이템 창이나 게시판을 열어도 항구 장면과 연결을 유지한다. 명시적인 항구 나가기는 LEAVE를 보내고, 포커스 해제와 패널 전환은 즉시 정지 상태를 처리한다. 로그아웃은 기존 인증 API를 사용한다. 장면 종료 시 연결, 타이머, 키 이벤트 및 Phaser 자원을 정리한다.

클라이언트와 서버 P3에 이 연결 방식을 구현했다. 공용 맵과 실제 게임 소켓으로 이동·재접속·손인사 등 통합 동작을 검증할 예정이다.

## 화면과 게임의 상태 관리

| 기능 | React | Phaser |
| --- | --- | --- |
| 이동과 입력 | 텍스트 입력이나 패널이 키보드를 사용할 때 게임 입력을 잠근다. | 이동을 멈추고 마지막 좌표를 전송한다. 다른 아바타의 이동은 계속 그린다. |
| 아바타 코디 | 아이템 목록과 미리보기 선택을 관리하고 적용 시 세 슬롯을 함께 저장한다. | 미리보기와 실제 착용 상태를 구분하고, 저장된 코디를 방향과 애니메이션 프레임에 맞춰 그린다. |
| 채팅 | 전송 모드와 한글 입력, 전체 채팅 목록을 관리한다. | 말풍선과 손인사를 해당 아바타 위에 표시한다. |
| 게시판 | 오늘 질문을 조회하고 답변 등록·수정·삭제와 작성값 보존을 처리한다. | 게시판 접근 범위를 판단하고 상호작용 키를 누르면 열기 요청을 보낸다. |
| 조명 | 게시판의 날짜 변경 확인에 한국 시간 계산을 사용한다. | 한국 시간에 맞춰 낮·노을·밤의 월드 색감과 가로등·등대 점등을 갱신한다. |

`HarborPage.tsx`는 현재 열린 패널과 본인 착용 정보를 관리한다. React는 `PhaserGame.tsx`를 통해 이동 허용 상태를 `HarborScene`에 전달하고, Phaser는 게시판 접근 여부와 E키 상호작용 요청을 콜백으로 보낸다. 장면 인스턴스는 유지하고 상태만 갱신한다. `HarborPanel.tsx`의 게시판·아이템 패널을 닫거나 Esc를 누르면 같은 위치에서 이동을 다시 시작한다. `EquipmentPanel.tsx`는 서버 아이템 목록과 편집 상태를 관리하고 `AvatarPreview.tsx`에서 방향별 착용을 표시한다. `QuestionPanel.tsx`는 질문과 답변 UI를 구성한다. 이동 중 매 프레임 바뀌는 위치는 Phaser가 관리한다. 실시간 연동에서는 `network/`가 서버 메시지를 한 번 받아 종류별로 전달한다. 예를 들어 `CHAT_MESSAGE`의 `GLOBAL`은 React 채팅 목록으로, `BUBBLE`은 Phaser 말풍선으로 보낸다.

P4에서는 `api/avatar.ts`가 목록 조회와 CSRF를 포함한 세 슬롯의 저장 요청을 수행한다. `HarborConnection`은 `HARBOR_SNAPSHOT`, `PLAYER_JOINED`, `EQUIPMENT_CHANGED`의 장착 상태를 관리하며 본인 저장 응답과 실시간 변경이 중복 반영되거나 이전 연결의 응답이 최신 상태를 덮어쓰지 않게 처리한다. `HarborScene`에서 본인·상대 `Player`에 장착 값을 반영하며 `AvatarAppearance`는 발 좌표와 현재 애니메이션 프레임을 기준으로 하나의 깊이에서 몸체와 아이템을 합성한다. 월드와 미리보기는 `avatarEquipment.ts`의 배치 계산을 공유한다. 몸체와 아이템 시트·아이콘은 `public/game-assets/`, JSON 메타데이터는 `src/game/assets/`에 두어 앱 번들에 포함한다. 아이템 창을 연 상태에서 연결이 끊기면 편집값을 보존하고 스냅샷을 다시 받을 때까지 저장을 잠근다. 동일 계정 연결 교체와 세션 종료 시 창을 정리한다.

P7의 `HarborLighting.ts`는 `utils/koreanTime.ts`에서 한국 시간의 현재 구간을 계산한다. 공용 맵의 가로등·등대 이미지 위치를 읽어 장면 생성 시 소등 텍스처와 야간 광원 텍스처를 만들고, 낮·노을·밤에 맞게 월드 오버레이 및 등대 프레임을 갱신한다. 오버레이는 전경·차양 위와 아바타 이름표 아래에 배치한다. 장면의 종료와 함께 조명 자원 및 탭 복귀 리스너를 정리한다.

P8의 `api/question.ts`는 공통 HTTP 요청과 CSRF 조회를 활용하며 오늘 질문·답변 목록 및 상태 변경 응답을 검증한다. `useQuestionBoard.ts`는 목록 조회, 본인 답변 식별, 등록·수정·삭제 요청, 오류와 날짜 변경 시 작성값을 관리한다. 질문과 답변 대상은 서버의 ID를 기준으로 확인하며 저장 후 목록을 다시 조회한다. 한국 시간 자정이나 탭 복귀에 오늘 질문을 확인하고, 이전 질문의 작성값은 패널에서 보존하여 본인이 새 질문에 사용할 수 있게 한다. 일시적인 재접속 중에는 게시판을 유지하며 새 상태 변경을 잠근다. 세션 종료 및 항구 퇴장 시 패널의 진행 중인 요청을 취소한다. 서버 P8의 실제 API 연동과 브라우저 동작 검증은 예정되어 있다.

## 맵과 에셋

개발 서버와 배포 빌드는 [공용 맵](../architecture.md#공용-데이터)에서 같은 항구를 읽는다. `HarborScene.ts`는 Vite의 `?url` 가져오기를 사용해 `shared/maps/harbor.json`을 로드하며 `vite.config.ts`는 개발 중 공용 맵 디렉터리 접근을 허용한다. 타일셋과 스프라이트는 `public/game-assets/`에 두고, 아이템 API의 ID를 해당 스프라이트에 연결한다. 맵의 좌표는 아바타 발 중앙을 기준으로 처리한다. 이동 속도와 충돌 기준은 [초기 맵 설계](map-design.md)를 따른다.

[화면과 장면 흐름](screen-flow.md) · [초기 맵 설계](map-design.md) · [아트·UI](art-ui.md) · [API 명세](../server/api.md)
