-- 역에 불 켜기 — 사용자가 문제를 다 맞힌 편과 노선(설계 2026-12-01-station-light).
-- 역 번호를 저장하지 않는다. 주제 없는 문서의 역은 주제에 이으면 번호가 바뀐다.
CREATE TABLE document_clear (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    user_id        BIGINT      NOT NULL,
    -- 문서를 지워도 줄은 남는다. 켠 역의 수가 줄면 레벨이 내려간다
    document_id    BIGINT      NULL,
    cleared_at     DATETIME(6) NOT NULL,
    -- 이 편을 마쳐 역이 켜졌으면 그때. 역 하나에 한 줄만 찍는다
    station_lit_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_document_clear UNIQUE (user_id, document_id),
    CONSTRAINT fk_document_clear_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_clear_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE line_clear (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    domain     VARCHAR(30) NOT NULL,
    cleared_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_line_clear UNIQUE (user_id, domain),
    CONSTRAINT fk_line_clear_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE,
    CONSTRAINT fk_line_clear_domain FOREIGN KEY (domain) REFERENCES domain_setting (domain) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
