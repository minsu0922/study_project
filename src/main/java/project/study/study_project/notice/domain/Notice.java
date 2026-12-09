package project.study.study_project.notice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/** 공지사항 — DB의 {@code notice} 테이블(V61). 누가 썼는지는 관리자 처리 기록에 남는다. */
@Entity
@Table(name = "notice")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    /** 글자 그대로 보여 준다. HTML로 그리면 관리자 계정을 뺏긴 순간 방문자 브라우저에서 스크립트가 돈다. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "view_count", nullable = false)
    private int viewCount;

    @Column(name = "popup_start")
    private LocalDateTime popupStart;

    @Column(name = "popup_end")
    private LocalDateTime popupEnd;

    /** 목록 맨 위에 둔다. */
    @Column(nullable = false)
    private boolean pinned;

    /** false면 관리 화면에만 보인다(다 쓰기 전에 감춰 두는 용도). */
    @Column(nullable = false)
    private boolean published;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public Notice(String title, String content, LocalDateTime popupStart, LocalDateTime popupEnd,
                  boolean pinned, boolean published) {
        update(title, content, popupStart, popupEnd, pinned, published);
    }

    /** 값 검사는 NoticeService가 한다. */
    public void update(String title, String content, LocalDateTime popupStart, LocalDateTime popupEnd,
                       boolean pinned, boolean published) {
        this.title = title;
        this.content = content;
        this.popupStart = popupStart;
        this.popupEnd = popupEnd;
        this.pinned = pinned;
        this.published = published;
    }
}
