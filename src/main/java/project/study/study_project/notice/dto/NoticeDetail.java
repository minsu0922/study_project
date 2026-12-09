package project.study.study_project.notice.dto;

import project.study.study_project.notice.domain.Notice;

import java.time.LocalDateTime;

/** 본문. previous·next는 없으면 null이다. 팝업과 관리 수정 화면도 이 모양을 쓴다. */
public record NoticeDetail(Long id, String title, String content, int viewCount,
                           LocalDateTime createdAt, LocalDateTime updatedAt,
                           LocalDateTime popupStart, LocalDateTime popupEnd,
                           boolean pinned, boolean published,
                           Link previous, Link next) {

    public record Link(Long id, String title) {
        static Link of(Notice n) {
            return n == null ? null : new Link(n.getId(), n.getTitle());
        }
    }

    public static NoticeDetail of(Notice n, Notice previous, Notice next) {
        return new NoticeDetail(n.getId(), n.getTitle(), n.getContent(), n.getViewCount(),
                n.getCreatedAt(), n.getUpdatedAt(), n.getPopupStart(), n.getPopupEnd(),
                n.isPinned(), n.isPublished(), Link.of(previous), Link.of(next));
    }
}
