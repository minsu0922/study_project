-- 자바 코드 노선(설계 2026-12-02-station-admin-code-line).
-- 코드 문제가 나온 코드 주제. 주제를 지워도 문제는 남는다
ALTER TABLE problem
    ADD COLUMN topic_id BIGINT NULL,
    ADD CONSTRAINT fk_problem_topic FOREIGN KEY (topic_id) REFERENCES topic_queue (id) ON DELETE SET NULL;

ALTER TABLE generated_problem_draft
    ADD COLUMN topic_id BIGINT NULL,
    ADD CONSTRAINT fk_problem_draft_topic FOREIGN KEY (topic_id) REFERENCES topic_queue (id) ON DELETE SET NULL;

-- 코드 역을 켠 기록. 문서가 없어 document_id는 NULL이다. 문서 역의 줄은 topic_id가 NULL이라 유일 제약에 걸리지 않는다
ALTER TABLE document_clear
    ADD COLUMN topic_id BIGINT NULL,
    ADD CONSTRAINT uk_document_clear_topic UNIQUE (user_id, topic_id),
    ADD CONSTRAINT fk_document_clear_topic FOREIGN KEY (topic_id) REFERENCES topic_queue (id) ON DELETE SET NULL;
