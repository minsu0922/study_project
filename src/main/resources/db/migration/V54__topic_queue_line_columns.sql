-- 노선도 역 이름과, 환승 후보를 확인한 때. 배치는 둘 다 쓰지 않아 _topics.json에 내보내지 않는다.
-- short_name이 비면 주제 문장을 줄여 쓴다. link_checked_at이 비면 「환승 확인 전」이다.
ALTER TABLE topic_queue
    ADD COLUMN short_name      VARCHAR(20) NULL,
    ADD COLUMN link_checked_at DATETIME(6) NULL;
