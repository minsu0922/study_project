-- 관리자가 주제 연결을 손으로 푼 문서. 「기존 문서 잇기」가 다시 잇지 않게 한다
ALTER TABLE document ADD COLUMN topic_unlinked BOOLEAN NOT NULL DEFAULT FALSE;
