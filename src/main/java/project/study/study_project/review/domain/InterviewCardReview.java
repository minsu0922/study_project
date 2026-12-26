package project.study.study_project.review.domain;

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

/**
 * 「몰랐다」를 고른 면접 질문 카드의 복습 상태(V67, docs/learning/36). 사용자×카드당 1행.
 * 카드는 저장하지 않으므로 (문서 slug, 질문 글자)로 가리킨다. 사다리를 다 오르면 행을 지운다.
 */
@Entity
@Table(name = "interview_card_review")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InterviewCardReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "document_slug", nullable = false, length = 150)
    private String documentSlug;

    @Column(nullable = false, length = 500)
    private String question;

    @Column(nullable = false)
    private int stage;

    @Column(name = "next_review_at", nullable = false)
    private LocalDateTime nextReviewAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public InterviewCardReview(Long userId, String documentSlug, String question, LocalDateTime nextReviewAt) {
        this.userId = userId;
        this.documentSlug = documentSlug;
        this.question = question;
        this.stage = 0;
        this.nextReviewAt = nextReviewAt;
    }

    /** 또 몰랐다 — 첫 칸으로 */
    public void resetToStart(LocalDateTime nextReviewAt) {
        this.stage = 0;
        this.nextReviewAt = nextReviewAt;
    }

    /** 알았다 — 다음 칸으로 */
    public void promote(int stage, LocalDateTime nextReviewAt) {
        this.stage = stage;
        this.nextReviewAt = nextReviewAt;
    }
}
