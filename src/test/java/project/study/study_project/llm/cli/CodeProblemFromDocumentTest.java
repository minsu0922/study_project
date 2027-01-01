package project.study.study_project.llm.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.TestDomains;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.ClaudeCodeProblemGenerator;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.client.SourceDocument;
import project.study.study_project.llm.dto.GeneratedBatchFile;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.FileFormats;
import project.study.study_project.llm.support.JsonMappers;
import project.study.study_project.llm.support.TopicQueue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 코드 문제 표시를 켠 개념 주제는 문서 다음 날 입문편을 근거로 코드 문제를 낸다(SR #441). */
class CodeProblemFromDocumentTest {

    private static final LocalDate DOC_DATE = LocalDate.of(2027, 1, 9);   // 토요일
    private static final String BODY = "# 필터와 인터셉터\n\n필터가 chain.doFilter를 부르지 않으면 뒤가 돌지 않는다.\n";

    @TempDir
    Path dir;

    private void writeTopics(String extra) throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), """
                { "topics": [ { "id": 62, "domain": "BACKEND_FRAMEWORK", "topic": "필터와 인터셉터", "beginnerTopicBox": "입문"%s } ] }
                """.formatted(extra));
    }

    private void writeDocument() throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트", DOC_DATE.toString(), DOC_DATE + "T00:00:00Z",
                TestDomains.BACKEND_FRAMEWORK, "test-model",
                new GeneratedDocumentItem("필터와 인터셉터", "filter-slug", BODY, List.of("spring")), null)
                .withTopicId(62L);
        Path docDir = Files.createDirectories(dir.resolve(BatchOptions.DOCUMENT_SUBDIR));
        JsonMappers.STRICT.writeValue(docDir.resolve(DOC_DATE + ".json").toFile(), file);
    }

    @Test
    @DisplayName("어제 문서의 주제가 코드 문제 표시를 켰으면 입문편·분야·주제를 재료로 준다")
    void flaggedTopicGivesDocumentSource() throws Exception {
        writeTopics(", \"codeProblems\": true");
        writeDocument();

        CodeProblemCli.DocumentSource source = CodeProblemCli.documentSourceFor(dir, DOC_DATE.plusDays(1));

        assertThat(source).isNotNull();
        assertThat(source.topic()).isEqualTo("필터와 인터셉터");
        assertThat(source.domain()).isEqualTo(TestDomains.BACKEND_FRAMEWORK);
        assertThat(source.document().slug()).isEqualTo("filter-slug");
        assertThat(source.document().contentMd()).isEqualTo(BODY);
    }

    @Test
    @DisplayName("표시를 켜지 않았거나, 문서 당일이면 문서 기반 코드 문제를 내지 않는다")
    void unflaggedOrWrongDayGivesNothing() throws Exception {
        writeDocument();
        writeTopics("");
        assertThat(CodeProblemCli.documentSourceFor(dir, DOC_DATE.plusDays(1))).isNull();

        writeTopics(", \"codeProblems\": true");
        assertThat(CodeProblemCli.documentSourceFor(dir, DOC_DATE)).isNull();
        assertThat(CodeProblemCli.documentSourceFor(dir, DOC_DATE.plusDays(2))).isNull();
    }

    @Test
    @DisplayName("주간 코드 주제는 일요일에 내고, 일요일을 문서 기반이 차지했으면 월요일로 미룬다")
    void weeklyTopicMovesToMondayWhenSundayTaken() throws Exception {
        LocalDate sunday = DOC_DATE.plusDays(1);
        assertThat(CodeProblemCli.weeklyDue(dir, sunday)).isTrue();
        assertThat(CodeProblemCli.weeklyDue(dir, sunday.plusDays(1))).as("일요일이 주간 주제였으면 월요일은 쉰다").isFalse();
        assertThat(CodeProblemCli.weeklyDue(dir, sunday.plusDays(2))).isFalse();

        GeneratedBatchFile docBased = new GeneratedBatchFile("테스트", sunday.toString(), sunday + "T00:00:00Z",
                TestDomains.BACKEND_FRAMEWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, "test-model",
                "filter-slug", List.of());
        Files.writeString(dir.resolve(CodeProblemCli.fileNameOf(sunday, Difficulty.BEGINNER)),
                FileFormats.toJson(CodeProblemCli.MAPPER, FileFormats.Kind.BATCH_PROBLEMS, docBased));
        assertThat(CodeProblemCli.weeklyDue(dir, sunday.plusDays(1))).isTrue();
    }

    @Test
    @DisplayName("문서 기반이면 프롬프트에 입문편 본문이 실리고, 스프링 분야만 스프링 지침이 붙는다")
    void promptCarriesDocumentAndSpringGuide() {
        SourceDocument doc = new SourceDocument("filter-slug", "필터와 인터셉터", BODY);
        Map<Difficulty, Integer> plan = CodeProblemCli.plan();

        String spring = ClaudeCodeProblemGenerator.buildPrompt("필터와 인터셉터", plan, List.of(), doc, null, TestDomains.BACKEND_FRAMEWORK);
        assertThat(spring).contains("[근거 문서] 필터와 인터셉터").contains("chain.doFilter를 부르지 않으면")
                .contains("MockMvc").contains("가르친 동작만")
                .as("심화편이 없으면 고급도 입문편에서 낸다").contains("고급도 입문편에서").doesNotContain("[심화편]");

        assertThat(ClaudeCodeProblemGenerator.buildPrompt("주제", plan, List.of(), doc, null, TestDomains.LANGUAGE_RUNTIME))
                .contains("[근거 문서]").doesNotContain("MockMvc");
        assertThat(ClaudeCodeProblemGenerator.buildPrompt("주제", plan, List.of(), null, null, TestDomains.BACKEND_FRAMEWORK))
                .as("문서 없는 주간 코드 주제는 지금과 같다")
                .isEqualTo(ClaudeCodeProblemGenerator.buildPrompt("주제", plan, List.of()));
    }

    @Test
    @DisplayName("심화편이 있으면 함께 넘겨 고급은 심화편 실패 조건 절에서 낸다(SR #443)")
    void advancedEditionFeedsAdvancedProblem() throws Exception {
        writeTopics(", \"codeProblems\": true");
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트", DOC_DATE.toString(), DOC_DATE + "T00:00:00Z",
                TestDomains.BACKEND_FRAMEWORK, "test-model",
                new GeneratedDocumentItem("필터와 인터셉터", "filter-slug", BODY, List.of("spring")),
                new GeneratedDocumentItem("필터와 인터셉터", "filter-slug-advanced", "# 심화\n\n## 어떤 때 통하지 않는가\n비동기 요청\n", List.of("spring")))
                .withTopicId(62L);
        JsonMappers.STRICT.writeValue(Files.createDirectories(dir.resolve(BatchOptions.DOCUMENT_SUBDIR))
                .resolve(DOC_DATE + ".json").toFile(), file);

        CodeProblemCli.DocumentSource source = CodeProblemCli.documentSourceFor(dir, DOC_DATE.plusDays(1));
        assertThat(source.advanced().slug()).isEqualTo("filter-slug-advanced");

        String prompt = ClaudeCodeProblemGenerator.buildPrompt(source.topic(), CodeProblemCli.plan(), List.of(),
                source.document(), source.advanced(), source.domain());
        assertThat(prompt).contains("고급은 [심화편]의 '어떤 때 통하지 않는가' 절에서").contains("[심화편] 필터와 인터셉터")
                .contains("비동기 요청").doesNotContain("고급도 입문편에서");
    }
}
