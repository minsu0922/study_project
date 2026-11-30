package project.study.study_project.map.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * 이어지는 주제 한 쌍(V53) — 다른 분야의 두 주제가 같은 장치를 다룬다.
 *
 * <p>주제를 연관관계로 잡지 않고 번호만 든다. 주제를 지우면 DB 외래키가 이 행도 지운다.
 */
@Entity
@Table(name = "topic_link")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TopicLink {

    public static final int MAX_REASON = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 두 주제 가운데 작은 번호. 순서만 바뀐 같은 쌍이 두 행이 되지 않게 한다. */
    @Column(name = "topic_a_id", nullable = false)
    private Long topicAId;

    @Column(name = "topic_b_id", nullable = false)
    private Long topicBId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TopicLinkStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TopicLinkSource source;

    /** 두 주제가 함께 다루는 장치 한 줄. */
    @Column(length = MAX_REASON)
    private String reason;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    private TopicLink(Long one, Long other, TopicLinkStatus status, TopicLinkSource source, String reason) {
        if (one.equals(other)) {
            throw new IllegalArgumentException("한 주제를 자기 자신과 이을 수 없습니다.");
        }
        this.topicAId = Math.min(one, other);
        this.topicBId = Math.max(one, other);
        this.status = status;
        this.source = source;
        this.reason = normalizeReason(reason);
    }

    /** 관리자 확인을 기다리는 쌍. */
    public static TopicLink candidate(Long one, Long other, TopicLinkSource source, String reason) {
        return new TopicLink(one, other, TopicLinkStatus.CANDIDATE, source, reason);
    }

    /** 관리자가 손으로 이은 쌍. 확인할 것이 없어 바로 승인이다. */
    public static TopicLink manual(Long one, Long other, String reason) {
        TopicLink link = new TopicLink(one, other, TopicLinkStatus.APPROVED, TopicLinkSource.MANUAL, reason);
        link.decidedAt = LocalDateTime.now();
        return link;
    }

    public void approve() {
        decide(TopicLinkStatus.APPROVED);
    }

    public void reject() {
        decide(TopicLinkStatus.REJECTED);
    }

    /** 이유를 적어 보냈을 때만 바꾼다. 빈칸이면 있던 이유를 둔다. */
    public void changeReason(String reason) {
        String next = normalizeReason(reason);
        if (next != null) {
            this.reason = next;
        }
    }

    private void decide(TopicLinkStatus next) {
        // 같은 버튼을 두 번 눌러도 처음 정한 때가 남는다
        if (status == next) {
            return;
        }
        this.status = next;
        this.decidedAt = LocalDateTime.now();
    }

    private static String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String text = reason.strip();
        return text.length() > MAX_REASON ? text.substring(0, MAX_REASON) : text;
    }
}
