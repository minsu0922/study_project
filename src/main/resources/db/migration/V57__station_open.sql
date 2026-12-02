-- 새 역 알림(설계 2026-12-02-new-station).
-- 역이 열린 때. 역 번호는 주제 번호이고, 주제 없는 문서의 역은 문서 번호에 음수 부호를 붙인다. 그래서 외래키를 걸지 않는다
CREATE TABLE station_open (
    station_id BIGINT      NOT NULL,
    -- NULL이면 장부를 처음 적은 날 이미 열려 있던 역이다
    opened_at  DATETIME(6) NULL,
    PRIMARY KEY (station_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 공사 중 역에서 「열리면 알려 주세요」를 누른 사람. 알림을 보내면 지운다
CREATE TABLE station_watch (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    topic_id   BIGINT      NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_station_watch UNIQUE (user_id, topic_id),
    KEY idx_station_watch_topic (topic_id),
    CONSTRAINT fk_station_watch_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE,
    CONSTRAINT fk_station_watch_topic FOREIGN KEY (topic_id) REFERENCES topic_queue (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
