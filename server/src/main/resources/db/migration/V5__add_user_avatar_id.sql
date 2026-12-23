ALTER TABLE users ADD COLUMN avatar_id TEXT;
ALTER TABLE users ADD CONSTRAINT users_avatar_id_check
    CHECK (avatar_id IN ('harbor-spirit', 'baby-seal', 'sea-otter'));
