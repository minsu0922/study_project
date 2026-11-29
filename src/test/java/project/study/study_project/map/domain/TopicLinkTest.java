package project.study.study_project.map.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TopicLinkTest {

    @Test
    @DisplayName("작은 번호를 앞에 두고, 자기 자신과는 잇지 않는다")
    void ordersPair() {
        TopicLink link = TopicLink.candidate(9L, 3L, TopicLinkSource.AI, " 커밋 ");

        assertThat(link.getTopicAId()).isEqualTo(3L);
        assertThat(link.getTopicBId()).isEqualTo(9L);
        assertThat(link.getReason()).isEqualTo("커밋");
        assertThatThrownBy(() -> TopicLink.manual(3L, 3L, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("승인과 거절을 오갈 수 있고, 같은 결정을 다시 해도 정한 때가 안 바뀐다")
    void decides() {
        TopicLink link = TopicLink.candidate(1L, 2L, TopicLinkSource.AI, null);
        assertThat(link.getDecidedAt()).isNull();

        link.approve();
        LocalDateTime first = link.getDecidedAt();
        assertThat(link.getStatus()).isEqualTo(TopicLinkStatus.APPROVED);
        link.approve();
        assertThat(link.getDecidedAt()).isSameAs(first);

        link.reject();
        assertThat(link.getStatus()).isEqualTo(TopicLinkStatus.REJECTED);
    }

    @Test
    @DisplayName("이유가 200자를 넘으면 자른다")
    void cutsLongReason() {
        assertThat(TopicLink.candidate(1L, 2L, TopicLinkSource.AI, "가".repeat(300)).getReason()).hasSize(200);
    }
}
