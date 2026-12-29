# 코디버스 ERD용 PostgreSQL 스키마

pgAdmin 4에서 ERD 작업용 데이터베이스를 선택하고 쿼리 도구에서 아래 SQL 블록을 한 번 실행한다. 테이블이 생성되면 해당 데이터베이스의 `ERD For Database`를 열어 테이블 관계를 확인하고 배치한다. [pgAdmin 4 ERD 도구](https://www.pgadmin.org/docs/pgadmin4/latest/erd_tool.html)

## 테이블 생성 SQL

```sql
BEGIN;

-- 코디버스 사용자와 디스코드 식별 정보를 저장한다.
CREATE TABLE users (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, -- DB가 자동 발급하는 사용자 ID
    discord_user_id TEXT NOT NULL UNIQUE, -- 중복을 허용하지 않는 디스코드 사용자 ID
    display_name TEXT NOT NULL, -- 아바타에 표시할 이름
    avatar_id TEXT, -- 기본 아바타 ID, 미선택 계정은 NULL
    CONSTRAINT users_avatar_id_check
        CHECK (avatar_id IN ('harbor-spirit', 'baby-seal', 'sea-otter'))
);

-- 모든 사용자가 쓸 수 있는 아바타 아이템을 저장한다.
CREATE TABLE avatar_items (
    id TEXT PRIMARY KEY, -- 클라이언트와 서버가 공유하는 아이템 ID
    name TEXT NOT NULL, -- 아이템 창에 표시할 이름
    slot_type TEXT NOT NULL, -- 아이템을 장착할 슬롯 유형
    -- 슬롯 유형을 모자, 얼굴 장식, 휴대품으로 제한한다.
    CONSTRAINT avatar_items_slot_type_check
        CHECK (slot_type IN ('HAT', 'FACE_ACCESSORY', 'HANDHELD')),
    -- 장착 테이블의 외래 키가 아이템 ID와 슬롯 유형을 함께 참조할 수 있게 한다.
    CONSTRAINT avatar_items_id_slot_type_key
        UNIQUE (id, slot_type)
);

-- 사용자별로 현재 슬롯에 장착한 아이템을 저장한다.
CREATE TABLE avatar_equipment (
    user_id BIGINT NOT NULL REFERENCES users (id), -- 아이템을 장착한 사용자의 외래 키
    slot_type TEXT NOT NULL, -- 장착 위치
    item_id TEXT NOT NULL, -- 슬롯에 장착한 아이템 ID
    -- 한 사용자에게 같은 슬롯의 장착 기록이 하나만 있도록 한다.
    PRIMARY KEY (user_id, slot_type),
    -- 장착한 아이템이 존재하고 슬롯 유형이 일치하는지 확인한다.
    CONSTRAINT avatar_equipment_item_slot_fkey
        FOREIGN KEY (item_id, slot_type)
        REFERENCES avatar_items (id, slot_type)
);

-- 게시판에 날짜별로 표시할 오늘의 질문을 저장한다.
CREATE TABLE daily_questions (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, -- DB가 자동 발급하는 질문 ID
    question_date DATE NOT NULL UNIQUE, -- 한국 시간 기준 날짜, 날짜당 질문 하나
    body TEXT NOT NULL -- 질문 본문
);

-- 사용자가 오늘의 질문에 작성한 답변을 저장한다.
CREATE TABLE answers (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, -- DB가 자동 발급하는 답변 ID
    question_id BIGINT NOT NULL REFERENCES daily_questions (id), -- 답변 대상 질문의 외래 키
    user_id BIGINT NOT NULL REFERENCES users (id), -- 작성자의 외래 키
    body TEXT NOT NULL, -- 답변 본문
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 기본값으로 현재 시각을 기록
    -- 같은 사용자가 한 질문에 작성할 수 있는 답변을 하나로 제한한다.
    CONSTRAINT answers_question_user_key UNIQUE (question_id, user_id)
);

COMMIT;
```

## 저장 규칙

- `users.discord_user_id`로 사용자를 식별한다. `display_name`은 디스코드 서버 닉네임, 디스코드 표시 이름, 사용자 이름 순으로 확인해 저장한다.
- `avatar_items`는 공용 아이템 목록이다. `HAT`, `FACE_ACCESSORY`, `HANDHELD`는 각각 모자, 얼굴 장식, 휴대품에 해당한다.
- `avatar_equipment`의 복합 기본 키로 사용자마다 슬롯 하나에 아이템 하나를 장착할 수 있다. 복합 외래 키로 아이템이 해당 슬롯에 속하는지 확인한다. 빈 슬롯은 장착 행이 없는 상태로 표현하고, 세 슬롯의 변경은 Spring에서 한 트랜잭션으로 저장한다.
- `daily_questions.question_date`는 한국 시간 기준 날짜를 저장한다. 날짜당 질문은 하나이며, `answers`는 질문당 사용자 한 명의 답변을 하나로 제한한다. 답변의 수정과 삭제는 Spring에서 작성자와 날짜를 검증한다.

## P4 확장 — 기본 아바타 선택 저장

`V5__add_user_avatar_id.sql`에서 `users`에 `avatar_id TEXT`를 추가한다. 값은 미선택 상태인 `NULL`과 `harbor-spirit`, `baby-seal`, `sea-otter`만 허용하도록 CHECK 제약을 정의한다. 이전 계정의 새 컬럼 값은 `NULL`로 두고 기존 아이템 장착 행을 그대로 보존한다. 기본 아바타를 선택할 때 사용자 행에 ID를 저장하며, 이후 디스코드 로그인에서 표시 이름을 갱신해도 해당 값을 유지한다.

기본 아바타와 `avatar_equipment`의 변경은 사용자 행의 잠금을 사용해 한 트랜잭션에서 확정한다. 위 테이블 생성 SQL에는 해당 컬럼과 제약을 포함한다. [서버 완료 기록](plans/completed/p4-avatar-selection.md)

## 초기 아이템

`V2__create_avatar_tables.sql`에서 아바타 관련 테이블을 만들고 `V3__seed_avatar_items.sql`에서 아래 9개 아이템을 Flyway로 등록한다. 웹은 API에서 받은 `id`로 Phaser의 스프라이트를 찾는다.

| ID | 이름 | 슬롯 |
| --- | --- | --- |
| `hat_sailor` | 선원 모자 | `HAT` |
| `hat_fishing` | 낚시 모자 | `HAT` |
| `hat_beanie` | 니트 비니 | `HAT` |
| `face_sunglasses` | 선글라스 | `FACE_ACCESSORY` |
| `face_round_glasses` | 둥근 안경 | `FACE_ACCESSORY` |
| `face_square_glasses` | 사각 안경 | `FACE_ACCESSORY` |
| `hand_fishing_rod` | 낚싯대 | `HANDHELD` |
| `hand_lantern` | 작은 랜턴 | `HANDHELD` |
| `hand_coffee` | 테이크아웃 커피잔 | `HANDHELD` |

## 이전 SQL로 만든 ERD용 DB 갱신

이전 SQL로 이미 테이블을 생성한 ERD용 DB에는 누락된 답변 고유 제약 및 기본 아바타 컬럼·제약을 추가하고 다이어그램을 새로 열면 된다. 이미 추가된 항목은 실행에서 제외한다.

```sql
ALTER TABLE answers
    ADD CONSTRAINT answers_question_user_key UNIQUE (question_id, user_id);
ALTER TABLE users ADD COLUMN avatar_id TEXT;
ALTER TABLE users ADD CONSTRAINT users_avatar_id_check
    CHECK (avatar_id IN ('harbor-spirit', 'baby-seal', 'sea-otter'));
```

[API 및 실시간 통신 명세](api.md)
