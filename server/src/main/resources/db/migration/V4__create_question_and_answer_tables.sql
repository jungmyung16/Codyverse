CREATE TABLE daily_questions (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    question_date DATE NOT NULL UNIQUE,
    body TEXT NOT NULL
);

CREATE TABLE answers (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    question_id BIGINT NOT NULL REFERENCES daily_questions (id),
    user_id BIGINT NOT NULL REFERENCES users (id),
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT answers_question_user_key UNIQUE (question_id, user_id)
);
