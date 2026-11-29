-- 노선도 환승 — 다른 분야의 두 주제가 같은 장치를 다룬다는 연결(설계 2026-11-29-tech-map-line).
-- 거절한 쌍도 남긴다. 지우면 다음 후보 찾기에서 같은 쌍이 또 올라온다.
-- topic_a_id < topic_b_id는 엔티티가 맞춘다. 그래야 순서만 바뀐 같은 쌍이 UNIQUE에 걸린다.
CREATE TABLE topic_link (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    topic_a_id BIGINT       NOT NULL,
    topic_b_id BIGINT       NOT NULL,
    status     VARCHAR(10)  NOT NULL,
    source     VARCHAR(10)  NOT NULL,
    reason     VARCHAR(200) NULL,
    created_at DATETIME(6)  NOT NULL,
    decided_at DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_topic_link_pair UNIQUE (topic_a_id, topic_b_id),
    CONSTRAINT fk_topic_link_a FOREIGN KEY (topic_a_id) REFERENCES topic_queue (id) ON DELETE CASCADE,
    CONSTRAINT fk_topic_link_b FOREIGN KEY (topic_b_id) REFERENCES topic_queue (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
