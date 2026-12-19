-- 제보가 들어온 순간의 질문을 제보에 남긴다(SR #231).
-- 문제를 고친 뒤 제보를 인정하면 고친 질문이 AI에게 나쁜 예로 갔다.
ALTER TABLE problem_report
    -- NULL 허용: 이 칸이 생기기 전 제보는 당시 질문을 알 수 없다. 그런 제보는 AI에게 보내지 않는다.
    ADD COLUMN question_snapshot TEXT NULL;
