package project.study.study_project.llm;

import project.study.study_project.llm.support.JsonMappers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.GeneratedProblemItem;
import project.study.study_project.llm.client.ProblemReview;
import project.study.study_project.llm.dto.GeneratedBatchFile;
import project.study.study_project.llm.dto.LlmDraftResponse;
import project.study.study_project.llm.service.DraftImportService;
import project.study.study_project.llm.service.LlmProblemService;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 검수 지적이 <b>배치 파일 → 초안 테이블 → 검수 응답</b>까지 닿는지 본다(docs/22 §6 2단계).
 *
 * <p>{@code SourceQuoteWiringTest}와 같은 종류다 — 규칙이 아니라 배선을 본다. 새 열(V29)이
 * 실제 MySQL에 쓰이고 읽히는지는 가짜 저장소로는 알 수 없다.
 *
 * <p>MySQL이 필요하다. 클래스 {@code @Transactional}로 롤백된다. 흡수를 끄는 이유도
 * {@code SourceQuoteWiringTest}와 같다.
 */
@SpringBootTest(properties = {"ratelimit.enabled=false", "llm.import.enabled=false"})
@Transactional
class AiFindingsWiringTest {

    /** 이 테스트의 초안만 걸러 내는 열쇠. 검수 목록은 근거 문서로 좁힐 수 있다. */
    private static final String SLUG = "ai-findings-wiring-test";

    @Autowired
    private DraftImportService draftImportService;
    @Autowired
    private LlmProblemService llmProblemService;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("파일의 검수 지적이 검수 응답에 한글 이름과 함께 실리고, 지적 없는 문제는 빈 목록이다")
    void findingsInFileReachReviewResponse() throws Exception {
        Path file = writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.CHOICE_CUE_LEAK, "보기만 봐도 고른다",
                        "4번만 길다\n나머지는 짧다"),
                // 근거 칸이 생기기 전의 지적 — 결론만 있어도 그대로 실려야 한다
                new ProblemReview.Finding(1, ProblemReview.FindingType.NO_SUPPORT, "근거 없음")));

        draftImportService.importFile(file);

        List<LlmDraftResponse> drafts = reviewList();
        assertThat(drafts).extracting(LlmDraftResponse::question).containsExactly("지적 없는 문제", "지적 있는 문제");
        assertThat(drafts.get(0).aiFindings()).isEmpty();
        assertThat(drafts.get(1).aiFindings()).containsExactly(
                new LlmDraftResponse.AiFinding("CHOICE_CUE_LEAK", "보기 단서 누설", "POLISH", "보기만 봐도 고른다",
                        List.of("4번만 길다", "나머지는 짧다"), null, null),
                new LlmDraftResponse.AiFinding("NO_SUPPORT", "문서에 근거 없음", "DEFECT", "근거 없음", List.of(),
                        null, null));
    }

    @Test
    @DisplayName("고친 문장 제안을 적용하면 그 보기만 바뀌고, 지적은 제안을 떼고 바꾼 내용을 처리 기록에 남긴다")
    void appliesSuggestionToPendingDraft() throws Exception {
        draftImportService.importFile(writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.SOLUTION, "풀이", "1번이 맞다"),
                new ProblemReview.Finding(1, ProblemReview.FindingType.CHOICE_CUE_LEAK, "보기만 봐도 고른다", "1번만 길다")
                        .withSuggestion(new ProblemReview.Suggestion(ProblemReview.FixTarget.CHOICE, 0, "짧은 정답")))));
        LlmDraftResponse before = reviewList().get(1);
        assertThat(before.aiFindings().get(0).grade()).isEqualTo("OPINION");
        assertThat(before.aiFindings().get(1).suggestion())
                .isEqualTo(new LlmDraftResponse.AiSuggestion("CHOICE", 0, "짧은 정답"));

        LlmDraftResponse after = llmProblemService.applyAiSuggestion(before.id(), 1);

        assertThat(after.choices()).extracting(c -> c.text())
                .containsExactly("짧은 정답", "오답 보기 1", "오답 보기 2", "오답 보기 3");
        assertThat(after.choices().get(0).correct()).isTrue();
        assertThat(after.aiFindings().get(1).suggestion()).isNull();
        assertThat(after.aiFindings().get(1).details()).containsExactly("1번만 길다");
        assertThat(after.aiFindings().get(1).resolution()).isEqualTo("제안 적용: 「정답 보기」 → 「짧은 정답」");
        assertThat(after.aiFindings().get(0).resolution()).as("다른 지적은 그대로").isNull();
        assertThat(reviewList().get(1).choices().get(0).text()).as("저장됐다").isEqualTo("짧은 정답");
    }

    @Test
    @DisplayName("해설과 오답 이유 제안은 그 칸만 바꾸고 보기 글과 정답은 그대로 둔다")
    void appliesExplanationAndRationaleSuggestions() throws Exception {
        draftImportService.importFile(writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.EXPLANATION_MISMATCH, "해설 어긋남", "근거")
                        .withSuggestion(new ProblemReview.Suggestion(ProblemReview.FixTarget.EXPLANATION, null, "고친 해설\n둘째 줄")),
                new ProblemReview.Finding(1, ProblemReview.FindingType.RATIONALE_MISMATCH, "오답 이유 어긋남", "2번: 근거")
                        .withSuggestion(new ProblemReview.Suggestion(ProblemReview.FixTarget.RATIONALE, 2, "고친 오답 이유")))));
        Long id = reviewList().get(1).id();

        llmProblemService.applyAiSuggestion(id, 0);
        LlmDraftResponse after = llmProblemService.applyAiSuggestion(id, 1);

        assertThat(after.explanation()).isEqualTo("고친 해설\n둘째 줄");
        assertThat(after.aiFindings().get(0).resolution()).as("여러 줄 해설도 적용 기록은 한 줄이다")
                .isEqualTo("제안 적용: 「해설: 왜 정답인지와 오답의 오해를 설명한다.」 → 「고친 해설 둘째 줄」");
        assertThat(after.choices().get(2).rationale()).isEqualTo("고친 오답 이유");
        assertThat(after.choices()).extracting(c -> c.text())
                .containsExactly("정답 보기", "오답 보기 1", "오답 보기 2", "오답 보기 3");
        assertThat(after.choices().get(0).correct()).isTrue();
        assertThat(after.aiFindings()).allSatisfy(f -> assertThat(f.suggestion()).isNull());
        assertThat(reviewList().get(1).explanation()).as("저장됐다").isEqualTo("고친 해설\n둘째 줄");
    }

    @Test
    @DisplayName("제안이 없는 지적이나 처리된 초안에는 적용할 수 없다")
    void rejectsApplyWithoutSuggestionOrAfterReview() throws Exception {
        draftImportService.importFile(writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.QUESTION_REVEALS, "되받는다", "근거")
                        .withSuggestion(new ProblemReview.Suggestion(ProblemReview.FixTarget.QUESTION, null, "고친 질문")),
                new ProblemReview.Finding(1, ProblemReview.FindingType.NO_SUPPORT, "근거 없음"))));
        Long id = reviewList().get(1).id();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> llmProblemService.applyAiSuggestion(id, 1))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> llmProblemService.applyAiSuggestion(id, 9))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);

        assertThat(llmProblemService.applyAiSuggestion(id, 0).question()).isEqualTo("고친 질문");
        llmProblemService.reject(id, project.study.study_project.llm.domain.RejectType.OTHER, "테스트");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> llmProblemService.applyAiSuggestion(id, 0))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);
    }

    @Test
    @DisplayName("제안 없는 문서 지적은 검수자가 고친 글로 반영하거나 영향 없음으로 처리하고, 두 번은 못 한다")
    void resolvesFindingWithoutSuggestion() throws Exception {
        draftImportService.importFile(writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.SOURCE_FLAGGED, "근거 문단 지적", "지적된 문장"),
                new ProblemReview.Finding(1, ProblemReview.FindingType.NO_SUPPORT, "근거 없음"))));
        Long id = reviewList().get(1).id();

        llmProblemService.resolveAiFinding(id, 0, ProblemReview.FixTarget.RATIONALE, 1, "  고친 오답 이유  ");
        LlmDraftResponse after = llmProblemService.resolveAiFinding(id, 1, null, null, null);

        assertThat(after.choices().get(1).rationale()).isEqualTo("고친 오답 이유");
        assertThat(after.choices().get(1).text()).isEqualTo("오답 보기 1");
        assertThat(after.aiFindings()).extracting(LlmDraftResponse.AiFinding::resolution)
                .containsExactly("직접 수정: 「」 → 「고친 오답 이유」", "문제 영향 없음");
        assertThat(after.aiFindings().get(0).details()).containsExactly("지적된 문장");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> llmProblemService.resolveAiFinding(id, 1, null, null, null))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);
    }

    @Test
    @DisplayName("고칠 칸을 골랐는데 글이 비었거나 보기 번호가 없으면 막는다")
    void rejectsBlankOrOutOfRangeEdit() throws Exception {
        draftImportService.importFile(writeFile(List.of(
                new ProblemReview.Finding(1, ProblemReview.FindingType.SOURCE_FLAGGED, "근거 문단 지적", "지적된 문장"))));
        Long id = reviewList().get(1).id();

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> llmProblemService.resolveAiFinding(id, 0, ProblemReview.FixTarget.QUESTION, null, " "))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> llmProblemService.resolveAiFinding(id, 0, ProblemReview.FixTarget.CHOICE, 9, "글"))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class);
        assertThat(reviewList().get(1).aiFindings().get(0).resolution()).isNull();
    }

    @Test
    @DisplayName("검수를 안 돌린 파일의 초안은 응답의 지적이 null이다 — 빈 목록과 달라야 한다")
    void unreviewedFileYieldsNull() throws Exception {
        draftImportService.importFile(writeFile(null));

        assertThat(reviewList()).hasSize(2)
                .allSatisfy(d -> assertThat(d.aiFindings()).isNull());
    }

    private List<LlmDraftResponse> reviewList() {
        return llmProblemService.getDrafts(null, null, null, SLUG, PageRequest.of(0, 20)).content();
    }

    private Path writeFile(List<ProblemReview.Finding> findings) throws Exception {
        GeneratedBatchFile batch = new GeneratedBatchFile(
                "테스트용", "2099-01-01", "2099-01-01T00:00:00Z",
                TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, "test-model",
                SLUG, List.of(item("지적 없는 문제"), item("지적 있는 문제")))
                .withReviewFindings(findings);
        Path file = tempDir.resolve("ai-findings-wiring-test.json");
        JsonMappers.STRICT.writeValue(file.toFile(), batch);
        return file;
    }

    private GeneratedProblemItem item(String question) {
        return new GeneratedProblemItem(question, "", "해설: 왜 정답인지와 오답의 오해를 설명한다.",
                List.of(new GeneratedProblemItem.GeneratedChoice("정답 보기", true),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 1", false),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 2", false),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 3", false)));
    }
}
