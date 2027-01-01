-- 개념 주제에서 자바 코드 문제도 낼지 정한다(SR #441). 켜면 문서가 나온 다음 날 코드 문제 배치가 입문편을 근거로 낸다.
ALTER TABLE topic_queue
    ADD COLUMN code_problems BOOLEAN NOT NULL DEFAULT FALSE;
