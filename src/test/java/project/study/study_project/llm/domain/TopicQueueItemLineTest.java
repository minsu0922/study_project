package project.study.study_project.llm.domain;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import project.study.study_project.global.common.DomainCode;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 이어지는 주제를 고를 때 보는 값이 바뀌었을 때만 「확인 전」으로 돌아간다. */
class TopicQueueItemLineTest {

    private static final DomainCode NETWORK = DomainCode.of("NETWORK");
    private static final String MEMO = "핵심 개념: 쿠키, 세션\n설명할 것: 왜 쓰나\n다루지 않을 것: JWT\n그림: 흐름도";
    private static final LocalDateTime CHECKED = LocalDateTime.of(2026, 11, 29, 12, 0);

    private TopicQueueItem item;

    @BeforeEach
    void setUp() {
        item = TopicQueueItem.fresh(NETWORK, "쿠키", MEMO, 1);
        item.markLinkChecked(CHECKED);
    }

    @Test
    @DisplayName("새 주제는 확인 전이다")
    void freshIsUnchecked() {
        assertThat(TopicQueueItem.fresh(NETWORK, "쿠키", MEMO, 1).getLinkCheckedAt()).isNull();
    }

    @Test
    @DisplayName("분야·주제 문장·핵심 개념·다루지 않을 것이 바뀌면 확인 전으로 돌아간다")
    void resetsWhenBasisChanges() {
        item.edit(DomainCode.of("OS"), "쿠키", MEMO);
        assertThat(item.getLinkCheckedAt()).isNull();

        item.markLinkChecked(CHECKED);
        item.edit(DomainCode.of("OS"), "쿠키와 세션", MEMO);
        assertThat(item.getLinkCheckedAt()).isNull();

        item.markLinkChecked(CHECKED);
        item.edit(DomainCode.of("OS"), "쿠키와 세션", MEMO.replace("쿠키, 세션", "쿠키"));
        assertThat(item.getLinkCheckedAt()).isNull();

        item.markLinkChecked(CHECKED);
        item.edit(DomainCode.of("OS"), "쿠키와 세션", MEMO.replace("쿠키, 세션", "쿠키").replace("JWT", "토큰"));
        assertThat(item.getLinkCheckedAt()).isNull();
    }

    @Test
    @DisplayName("그대로 저장하거나 「설명할 것」·「그림」만 바뀌면 확인한 때가 남는다")
    void keepsWhenOtherPartsChange() {
        item.edit(NETWORK, "쿠키", MEMO.replace("\n", "\r\n"));
        item.edit(NETWORK, "쿠키", "핵심 개념: 쿠키, 세션\n다루지 않을 것: JWT\n그림: 시퀀스");

        assertThat(item.getLinkCheckedAt()).isEqualTo(CHECKED);
    }

    @Test
    @DisplayName("주제 문장이 바뀌면 역 이름을 지우고, 메모만 바뀌면 둔다")
    void clearsShortNameWhenTopicChanges() {
        ReflectionTestUtils.setField(item, "shortName", "쿠키");

        item.edit(NETWORK, "쿠키", "핵심 개념: 쿠키");
        assertThat(item.getShortName()).isEqualTo("쿠키");

        item.edit(NETWORK, "세션", "핵심 개념: 쿠키");
        assertThat(item.getShortName()).isNull();
    }
}
