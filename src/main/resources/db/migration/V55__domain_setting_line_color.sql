-- 노선 색 번호(1~16). 실제 색은 CSS 변수 --line-1 ~ --line-16에 있다.
-- 순서에서 계산하지 않고 저장한다. 분야 순서를 바꿔도 노선 색은 그대로여야 한다.
ALTER TABLE domain_setting ADD COLUMN line_color INT NOT NULL DEFAULT 1;

UPDATE domain_setting d
    JOIN (SELECT domain, ROW_NUMBER() OVER (ORDER BY sort_order, domain) AS rn FROM domain_setting) x
        ON x.domain = d.domain
SET d.line_color = MOD(x.rn - 1, 16) + 1;
