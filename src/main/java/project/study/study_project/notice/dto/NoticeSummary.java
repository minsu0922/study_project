package project.study.study_project.notice.dto;

import project.study.study_project.notice.domain.Notice;

import java.time.LocalDateTime;

/** 목록 한 줄. 관리 목록도 같은 모양을 쓴다(팝업 기간을 보여 주려고). */
public record NoticeSummary(Long id, String title, int viewCount, LocalDateTime createdAt,
                            LocalDateTime popupStart, LocalDateTime popupEnd) {

    public static NoticeSummary from(Notice n) {
        return new NoticeSummary(n.getId(), n.getTitle(), n.getViewCount(), n.getCreatedAt(),
                n.getPopupStart(), n.getPopupEnd());
    }
}
