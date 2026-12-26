-- 면접 질문 카드 복습(SR #336, docs/learning/36).
-- 카드는 따로 저장하지 않으므로 문제 번호 대신 (문서 slug, 질문 글자)로 카드를 가리킨다.
-- 문서를 고쳐 질문 글자가 바뀌면 이 행은 짝을 잃고 복습에 나오지 않는다.
CREATE TABLE interview_card_review (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    user_id        BIGINT       NOT NULL,
    document_slug  VARCHAR(150) NOT NULL,
    question       VARCHAR(500) NOT NULL,
    stage          INT          NOT NULL DEFAULT 0,   -- 사다리 칸(0..4), 간격은 ReviewService.INTERVAL_DAYS
    next_review_at DATETIME(6)  NOT NULL,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    -- 사용자×카드당 1행. utf8mb4에서 (150+500)×4바이트라 인덱스 상한 3072바이트 안에 든다
    UNIQUE KEY uk_cardreview_user_card (user_id, document_slug, question),
    KEY idx_cardreview_user_due (user_id, next_review_at),
    CONSTRAINT fk_cardreview_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE
);
