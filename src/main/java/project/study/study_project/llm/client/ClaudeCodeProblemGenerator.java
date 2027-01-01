package project.study.study_project.llm.client;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.ThinkingConfigAdaptive;
import lombok.extern.slf4j.Slf4j;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.util.List;
import java.util.Map;

/**
 * 자바 코드 문제 생성 — 주제 하나로 코드 문제 여러 개를 낸다.
 *
 * <p>정답의 근거는 실행 결과이고, 배치가 생성 직후 코드를 실제로 돌려 대조한다.
 * 코드 표시를 켠 개념 주제는 입문편을 함께 받아 그 범위 안에서 묻는다(SR #441).
 * 그래서 프롬프트는 "맞는 문제를 써라"보다 "기계가 대조할 수 있게 써라"에 무게를 둔다.
 */
@Slf4j
public class ClaudeCodeProblemGenerator {

    /** 스프링 코드 문제 5개(문제당 45줄 안팎)와 사고 과정이 16,000을 넘어 답이 잘렸다(SR #445). 쓴 만큼만 과금된다 */
    private static final long MAX_TOKENS = 32_000L;

    /** 코드 문제 난이도의 정의. 검수의 "모르고 풀기"도 같은 정의로 급을 매긴다. */
    static final String DIFFICULTY_GUIDE = Prompts.load("code-problem/difficulty-guide.txt");

    static final String SYSTEM_PROMPT = Prompts.load("code-problem/system.txt").formatted(DIFFICULTY_GUIDE);
    static final String DOCUMENT_GUIDE = Prompts.load("code-problem/document-guide.txt");
    static final String SPRING_GUIDE = Prompts.load("code-problem/spring-guide.txt");

    private final String model;

    public ClaudeCodeProblemGenerator(String model) {
        this.model = model;
    }

    /**
     * @param topic      코드 문제 주제(예: "==과 equals, Integer 캐시")
     * @param plan       난이도별 문제 수. 순서대로 낸다
     * @param avoidCodes 같은 주제로 전에 낸 코드. 주제가 되풀이되므로 겹치지 않게 보여 준다
     */
    public List<CodeProblem.Item> generate(String topic, Map<Difficulty, Integer> plan, List<String> avoidCodes) {
        return generate(topic, plan, avoidCodes, null, null, null);
    }

    /**
     * 문서 기반 코드 문제(SR #441). {@code source}가 있으면 그 본문 안에서만 묻게 하고,
     * 스프링 분야면 MockMvc로 도는 스프링 코드를 쓰게 한다. 실행 장치가 스프링을 돌린다(SR #439).
     * {@code advanced}(심화편)가 있으면 고급 문제는 거기서 낸다(SR #443).
     */
    public List<CodeProblem.Item> generate(String topic, Map<Difficulty, Integer> plan, List<String> avoidCodes,
                                           SourceDocument source, SourceDocument advanced, DomainCode domain) {
        StructuredMessageCreateParams<CodeProblem.Batch> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                // 실행 결과를 한 줄씩 따라가야 하는 일이라 사고를 켠다
                .thinking(ThinkingConfigAdaptive.builder().build())
                .system(SYSTEM_PROMPT)
                .outputConfig(CodeProblem.Batch.class)
                .addUserMessage(buildPrompt(topic, plan, avoidCodes, source, advanced, domain))
                .build();
        try {
            return java.util.Optional.ofNullable(ClaudeCalls.create("코드 문제 생성", params).value())
                    .map(CodeProblem.Batch::problems)
                    .orElseThrow(() -> new BusinessException(ErrorCode.LLM_003, "모델 응답에 문제 목록이 없어요."));
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 호출 실패(코드 문제 생성): status={}, message={}", e.statusCode(), e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "Claude API 오류: " + e.getMessage());
        } catch (AnthropicIoException e) {
            log.warn("Claude API 네트워크 오류(코드 문제 생성): {}", e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "네트워크 오류로 생성에 실패했어요.");
        }
    }

    /** 요청 글. 테스트가 다른 패키지에서 부른다. */
    public static String buildPrompt(String topic, Map<Difficulty, Integer> plan, List<String> avoidCodes) {
        return buildPrompt(topic, plan, avoidCodes, null, null, null);
    }

    /** 스프링 코드를 쓰게 할 분야. 실행 장치가 얹은 라이브러리가 스프링 MVC까지라 이 분야만 연다 */
    static boolean springDomain(DomainCode domain) {
        return domain != null && "BACKEND_FRAMEWORK".equals(domain.value());
    }

    public static String buildPrompt(String topic, Map<Difficulty, Integer> plan, List<String> avoidCodes,
                                     SourceDocument source, SourceDocument advanced, DomainCode domain) {
        String base = basePrompt(topic, plan, avoidCodes);
        if (source == null) {
            return base;
        }
        String editions = advanced == null
                ? "- 근거 문서는 입문편 한 편이다. 고급도 입문편에서 내되, 실패하는 조건이나 순서가 꼬이는 경우를 묻는다."
                : "- 초급·중급은 [근거 문서](입문편)에서만 낸다. 고급은 [심화편]의 '%s' 절에서 낸다."
                        .formatted(ClaudeDocumentGenerator.FAILURE_MODE_SECTION.replace("## ", ""));
        StringBuilder sb = new StringBuilder(base).append('\n').append(DOCUMENT_GUIDE.strip()).append('\n')
                .append(editions).append('\n');
        if (springDomain(domain)) {
            sb.append('\n').append(SPRING_GUIDE.strip()).append('\n');
        }
        sb.append("\n[근거 문서] ").append(source.title()).append('\n').append(source.contentMd().strip()).append('\n');
        if (advanced != null) {
            sb.append("\n[심화편] ").append(advanced.title()).append('\n').append(advanced.contentMd().strip()).append('\n');
        }
        return sb.toString();
    }

    private static String basePrompt(String topic, Map<Difficulty, Integer> plan, List<String> avoidCodes) {
        int total = plan.values().stream().mapToInt(Integer::intValue).sum();
        StringBuilder sb = new StringBuilder("주제: ").append(topic).append('\n')
                .append("문제 수: ").append(total).append("개 (");
        plan.forEach((difficulty, count) -> sb.append(difficulty.getDisplayName()).append(' ').append(count).append("개, "));
        sb.setLength(sb.length() - 2);
        sb.append(")\n유형은 세 가지 이상 섞고, 이 주제에 맞지 않는 유형은 억지로 쓰지 않는다.\n");
        if (avoidCodes != null && !avoidCodes.isEmpty()) {
            sb.append("\n같은 주제로 전에 낸 코드다. 같은 함정을 다시 쓰지 말고 다른 지점을 물어라.\n");
            for (int i = 0; i < avoidCodes.size(); i++) {
                sb.append("\n[전에 낸 코드 ").append(i + 1).append("]\n").append(avoidCodes.get(i).strip()).append('\n');
            }
        }
        return sb.toString();
    }
}
