package project.study.study_project.inquiry.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 이용자의 문의 하나와 운영자의 답 하나(V64). */
@Entity
@Table(name = "inquiry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Inquiry {

    /** 문의와 답의 글자 수 한도. DB 컬럼 길이와 같다 */
    public static final int TEXT_MAX = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InquiryCategory category;

    @Column(nullable = false, length = TEXT_MAX)
    private String body;

    @Column(length = TEXT_MAX)
    private String answer;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** {@code null}이면 아직 답하지 않았다 */
    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    private Inquiry(Long userId, InquiryCategory category, String body, LocalDateTime now) {
        this.userId = userId;
        this.category = category;
        this.body = body;
        this.createdAt = now;
    }

    public static Inquiry of(Long userId, InquiryCategory category, String body, LocalDateTime now) {
        return new Inquiry(userId, category, body, now);
    }

    public boolean isAnswered() {
        return answeredAt != null;
    }

    public void answer(String answer, LocalDateTime now) {
        this.answer = answer;
        this.answeredAt = now;
    }
}
