-- V4 적용 후 psql에서 실행한다. 날짜는 한국 시간 기준이며 같은 날짜의 질문은 덮어쓰지 않는다.
-- 예시 (저장소 루트에서 실행)
-- psql -X -d codyverse -v question_date=2026-12-25 -v body="올해 가장 기억에 남는 일은?" -f server/scripts/register_daily_question.sql
\set ON_ERROR_STOP on

INSERT INTO daily_questions (question_date, body)
VALUES (:'question_date'::date, NULLIF(btrim(:'body'), ''))
RETURNING id, question_date, body;
