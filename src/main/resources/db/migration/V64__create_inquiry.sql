-- V64__create_inquiry.sql — 이용자 문의와 운영자의 답(SR #150)
-- 답은 문의 하나에 하나다. 되물으려면 새로 문의한다. 주고받는 대화가 필요해지면 답을 다른 표로 뺀다.
CREATE TABLE inquiry (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    user_id     BIGINT        NOT NULL,
    category    VARCHAR(20)   NOT NULL,              -- enum InquiryCategory
    body        VARCHAR(1000) NOT NULL,
    answer      VARCHAR(1000) NULL,
    created_at  DATETIME(6)   NOT NULL,
    answered_at DATETIME(6)   NULL,                  -- NULL이면 아직 답하지 않았다
    PRIMARY KEY (id),
    -- 탈퇴하면 문의도 지운다. 계정 이야기가 들어 있을 수 있다
    CONSTRAINT fk_inquiry_user FOREIGN KEY (user_id) REFERENCES user (id) ON DELETE CASCADE,
    KEY idx_inquiry_user (user_id, id),
    KEY idx_inquiry_answered (answered_at, id)       -- 관리 콘솔의 「답할 것」과 배지
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
