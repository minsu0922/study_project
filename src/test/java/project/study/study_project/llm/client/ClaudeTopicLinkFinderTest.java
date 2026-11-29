package project.study.study_project.llm.client;

import com.anthropic.models.messages.MessageCreateParams;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ClaudeTopicLinkFinderTest {

    @Test
    @DisplayName("응답 스키마가 SDK 검증을 통과한다")
    void schemaIsValid() {
        assertThatCode(() -> MessageCreateParams.builder()
                .model("claude-opus-5-5").maxTokens(1_000L)
                .outputConfig(TopicLinkFinder.Result.class)
                .addUserMessage("스키마 검증용").build()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("찾을 주제, 이미 있는 쌍, 전체 주제를 나눠 싣는다")
    void buildsPrompt() {
        String prompt = ClaudeTopicLinkFinder.buildPrompt(List.of(
                        new TopicLinkFinder.Topic(1L, "NETWORK", "쿠키", "쿠키, 세션", "JWT"),
                        new TopicLinkFinder.Topic(2L, "SECURITY", "세션과 토큰", null, null)),
                Set.of(1L), List.of(new TopicLinkFinder.Pair(1L, 2L)), 2);

        assertThat(prompt).contains("# 찾을 주제\n- 1\n\n")
                .contains("2개까지")
                .contains("# 이미 있는 쌍(다시 내지 마라)\n- 1 2\n")
                .contains("- 1 [NETWORK] 쿠키 / 핵심 개념: 쿠키, 세션 / 다루지 않을 것: JWT\n")
                .contains("- 2 [SECURITY] 세션과 토큰\n");
    }

    @Test
    @DisplayName("이미 있는 쌍이 없으면 없다고 적는다")
    void saysNoneWhenNoPairs() {
        assertThat(ClaudeTopicLinkFinder.buildPrompt(List.of(), Set.of(), List.of(), 2))
                .contains("# 이미 있는 쌍(다시 내지 마라)\n없음\n");
    }
}
