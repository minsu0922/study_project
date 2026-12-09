-- 상단 고정과 공개 여부. 이미 있는 공지는 공개 상태로 둔다(지금까지 저장하면 바로 공개였다).
ALTER TABLE notice
    ADD COLUMN pinned    BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN published BOOLEAN NOT NULL DEFAULT TRUE;
