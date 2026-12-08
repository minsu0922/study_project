-- 파일 경로가 "documents/concept/날짜-slug.json" 꼴이라 긴 slug면 100자를 넘어 들여오기가 롤백됐다
ALTER TABLE imported_draft_file MODIFY filename VARCHAR(255) NOT NULL;
