-- 공지사항(dev-notes notice-board 모듈). 팝업 기간이 둘 다 있고 지금이 그 사이면 첫 화면에 팝업으로 띄운다.
CREATE TABLE notice (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    title        VARCHAR(200) NOT NULL,
    content      TEXT         NOT NULL,
    view_count   INT          NOT NULL DEFAULT 0,
    popup_start  DATETIME(6)  NULL,
    popup_end    DATETIME(6)  NULL,
    created_at   DATETIME(6)  NOT NULL,
    updated_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_notice_popup (popup_end, popup_start)
);
