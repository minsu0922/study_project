package project.study.study_project.llm.client;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import lombok.extern.slf4j.Slf4j;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.util.List;

/** Claude API 기반 문서 교정 교열기. 배치({@code DocumentBatch})와 평가 CLI가 직접 만든다. */
@Slf4j
public class ClaudeDocumentPolisher implements DocumentPolisher {

    /** 고친 곳만 받지만 거의 모든 문장을 고치는 원고도 있어 생성과 같은 상한을 둔다. 잘리면 목록이 깨진다. */
    static final long MAX_TOKENS = 64_000L;

    static final String SYSTEM_PROMPT = Prompts.load("document-polish/system.txt");

    private final String model;

    public ClaudeDocumentPolisher(String model) {
        this.model = model;
    }

    @Override
    public String polish(String title, String contentMd, DocumentEdition edition) {
        // 사고는 켜지 않는다(사용자 확정 2026-11-18). 문장만 고치는 일이라 출력 요금만 는다
        StructuredMessageCreateParams<PolishEdits> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                .system(SYSTEM_PROMPT)
                .outputConfig(PolishEdits.class)
                .addUserMessage(buildPrompt(title, contentMd))
                .build();

        ClaudeCalls.Result<PolishEdits> result;
        try {
            result = ClaudeCalls.create("문서 교정 교열(" + edition.getDisplayName() + ")", params);
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 호출 실패(문서 교정 교열 {}): status={}, message={}", edition, e.statusCode(), e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "Claude API 오류: " + e.getMessage());
        } catch (AnthropicIoException e) {
            log.warn("Claude API 네트워크 오류(문서 교정 교열 {}): {}", edition, e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "네트워크 오류로 문서 교정 교열에 실패했어요.");
        }
        if (result.truncated()) {
            throw new BusinessException(ErrorCode.LLM_003, "교정 교열 응답이 MAX_TOKENS에서 잘렸습니다.");
        }
        List<PolishEdits.Edit> edits = result.value() == null ? null : result.value().edits();
        if (edits == null) {
            throw new BusinessException(ErrorCode.LLM_003, "교정 교열 응답에 고친 곳 목록이 없어요.");
        }
        return apply(contentMd, edits, edition);
    }

    /**
     * 고친 곳을 원고에 차례로 끼워 넣는다. before가 원고에 없거나 두 번 이상 나오면 그 수정만 버린다.
     * 어디에 끼울지 모르는 수정을 짐작해 넣으면 엉뚱한 문장이 바뀐다.
     */
    static String apply(String contentMd, List<PolishEdits.Edit> edits, DocumentEdition edition) {
        String text = contentMd;
        int skipped = 0;
        for (PolishEdits.Edit e : edits) {
            String before = e == null ? null : e.before();
            int at = before == null || before.isEmpty() ? -1 : text.indexOf(before);
            if (at < 0 || text.indexOf(before, at + 1) >= 0) {
                skipped++;
                continue;
            }
            String after = e.after() == null ? "" : e.after();
            text = text.substring(0, at) + after + text.substring(at + before.length());
        }
        if (skipped > 0) {
            log.info("문서 교정 교열({}): 고친 곳 {}개 중 {}개는 원고에서 자리를 못 찾아 버림", edition, edits.size(), skipped);
        }
        return text;
    }

    static String buildPrompt(String title, String contentMd) {
        return "아래 문서를 교정 교열하라.\n\n# 제목\n" + title + "\n\n# 본문\n" + contentMd;
    }
}
