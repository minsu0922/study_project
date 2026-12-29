-- 주제마다 만들 편을 고른다(SR #401). 입문편은 늘 만든다. 기본은 지금처럼 세 편 다.
ALTER TABLE topic_queue
    ADD COLUMN skip_concept  BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN skip_advanced BOOLEAN NOT NULL DEFAULT FALSE;
