-- 주제마다 입문편 코드 예제 개수를 정한다(SR #407). NULL이면 프롬프트 기본(코드 주제 2개까지)을 따른다.
ALTER TABLE topic_queue
    ADD COLUMN beginner_code_examples INT NULL;
