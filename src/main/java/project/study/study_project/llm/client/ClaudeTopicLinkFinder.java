package project.study.study_project.llm.client;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.ThinkingConfigAdaptive;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.util.List;
import java.util.Set;

/** Claude에게 이어지는 주제 후보를 묻는다. 글 본문은 보내지 않고 주제 문장과 메모 두 칸만 보낸다. */
@Slf4j
@Component
public class ClaudeTopicLinkFinder implements TopicLinkFinder {

    private static final long MAX_TOKENS = 16_000L;

    static final String SYSTEM_PROMPT = Prompts.load("topic-link/system.txt");

    private final String model;

    public ClaudeTopicLinkFinder(@Value("${llm.generation.model:claude-opus-5-5}") String model) {
        this.model = model;
    }

    @Override
    public List<Suggestion> find(List<Topic> topics, Set<Long> targetIds, List<Pair> decided, int maxPerTopic) {
        StructuredMessageCreateParams<Result> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                // 낱말이 겹치는 것과 같은 장치를 다루는 것을 갈라야 해서 사고를 켠다
                .thinking(ThinkingConfigAdaptive.builder().build())
                .system(SYSTEM_PROMPT)
                .addUserMessage(buildPrompt(topics, targetIds, decided, maxPerTopic))
                .outputConfig(Result.class)
                .build();
        try {
            var response = ClaudeCalls.create("이어지는 주제 후보", params);
            // 잘린 답을 받아들이면 못 받은 주제까지 확인한 것으로 남는다
            if (response.truncated() || response.value() == null || response.value().suggestions() == null) {
                throw new BusinessException(ErrorCode.LLM_003, "모델 응답에 이어지는 주제 후보가 없거나 잘렸습니다.");
            }
            return response.value().suggestions();
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 호출 실패(이어지는 주제 후보): status={}, message={}", e.statusCode(), e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "Claude API 오류: " + e.getMessage());
        } catch (AnthropicIoException e) {
            log.warn("Claude API 네트워크 오류(이어지는 주제 후보): {}", e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "네트워크 오류로 이어지는 주제를 찾지 못했습니다.");
        }
    }

    static String buildPrompt(List<Topic> topics, Set<Long> targetIds, List<Pair> decided, int maxPerTopic) {
        StringBuilder sb = new StringBuilder("[찾을 주제]에 적은 주제마다 환승 후보를 ")
                .append(maxPerTopic).append("개까지 골라라. 없으면 내지 마라.\n\n# 찾을 주제\n");
        topics.stream().filter(t -> targetIds.contains(t.id())).forEach(t -> sb.append("- ").append(t.id()).append('\n'));
        sb.append("\n# 이미 있는 쌍(다시 내지 마라)\n");
        if (decided.isEmpty()) {
            sb.append("없음\n");
        }
        decided.forEach(p -> sb.append("- ").append(p.one()).append(' ').append(p.other()).append('\n'));
        sb.append("\n# 전체 주제\n");
        for (Topic t : topics) {
            sb.append("- ").append(t.id()).append(" [").append(t.domain()).append("] ").append(t.topic());
            if (t.concepts() != null) {
                sb.append(" / 핵심 개념: ").append(t.concepts());
            }
            if (t.outOfScope() != null) {
                sb.append(" / 다루지 않을 것: ").append(t.outOfScope());
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
