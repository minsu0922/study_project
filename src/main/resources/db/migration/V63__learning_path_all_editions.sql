-- 켜면 사용자 코스가 단계 문서마다 같은 주제의 공개된 다른 편(개념편·입문편·심화편)도 단계로 담는다.
-- 입문자·중급자 코스처럼 한 편만 고른 코스는 끈 채 둔다(SR #111)
ALTER TABLE learning_path ADD COLUMN all_editions BOOLEAN NOT NULL DEFAULT FALSE;
