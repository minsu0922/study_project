-- V65__social_account.sql — 소셜 로그인(SR #154, docs/34)
CREATE TABLE social_account (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    user_id          BIGINT       NOT NULL,
    provider         VARCHAR(20)  NOT NULL,          -- enum SocialProvider
    -- 제공자가 주는 고유 번호. 대소문자를 구분해야 한다. 기본 콜레이션(ai_ci)이면 다른 사람을 같은 사람으로 본다
    provider_user_id VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_social_provider_user UNIQUE (provider, provider_user_id),
    CONSTRAINT uk_social_user_provider UNIQUE (user_id, provider),
    CONSTRAINT fk_social_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 소셜로 가입한 회원은 아이디와 비밀번호가 없다
ALTER TABLE `user` MODIFY COLUMN username VARCHAR(30) NULL;
ALTER TABLE `user` MODIFY COLUMN password_hash VARCHAR(255) NULL;
