package project.study.study_project.llm.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.TestDomains;
import project.study.study_project.llm.client.DocumentEdition;
import project.study.study_project.llm.client.DocumentFactChecker;
import project.study.study_project.llm.client.DocumentReaderCheck;
import project.study.study_project.llm.client.FactCheckFinding;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.FileFormats;
import project.study.study_project.llm.support.JsonMappers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** 교정 교열·사실 검수·독자 점검이 개념편까지 세 편을 도는지(설계 2026-12-03 6.1 12번). API는 부르지 않는다 */
class DocumentBatchConceptChecksTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 4);

    @TempDir
    Path tmp;

    private static GeneratedDocumentItem item(String slug, String body) {
        return new GeneratedDocumentItem("데드락", slug, body, List.of("os"));
    }

    private static GeneratedDocumentFile threeEditions() {
        return new GeneratedDocumentFile("t", DATE.toString(), "t", TestDomains.OS, "m",
                item("deadlock", "# 입문편\n\n입문 원고.\n"), item("deadlock-advanced", "# 심화편\n\n심화 원고.\n"))
                .withConceptDocument(item("deadlock-concept", "# 개념편\n\n개념 원고.\n"));
    }

    private Path write(GeneratedDocumentFile file) throws Exception {
        Path out = Files.createDirectories(tmp.resolve("documents")).resolve(DATE + ".json");
        Files.writeString(out, FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, file));
        return out;
    }

    private static GeneratedDocumentFile read(Path out) throws Exception {
        return FileFormats.read(JsonMappers.STRICT, out, FileFormats.Kind.DOCUMENTS, GeneratedDocumentFile.class);
    }

    @Test
    void 독자는_개념편_입문편_심화편_차례로_앞_편을_읽고_온다() throws Exception {
        Path out = write(threeEditions());
        List<String> seen = new CopyOnWriteArrayList<>();
        DocumentReaderCheck spy = (title, content, edition, earlier, prior) -> {
            seen.add(edition + "|" + (prior == null ? "-" : prior.lines().findFirst().orElse("")));
            return List.of();
        };
        DocumentFactChecker facts = (title, content, edition) -> List.of(new FactCheckFinding(
                content.lines().skip(2).findFirst().orElse(""), FactCheckFinding.Kind.FACT_ERROR, "틀림", "고침",
                FactCheckFinding.Confidence.HIGH));

        DocumentBatch.checkAndAttach(out, threeEditions(), DATE, facts, spy, List.of());

        assertThat(seen).containsExactlyInAnyOrder("CONCEPT|-", "BEGINNER|# 개념편", "ADVANCED|# 입문편");
        GeneratedDocumentFile after = read(out);
        assertThat(after.factFindings()).extracting(FactCheckFinding::quote)
                .containsExactlyInAnyOrder("개념 원고.", "입문 원고.", "심화 원고.");
        assertThat(after.readerFindings().concept()).isEmpty();
        assertThat(after.conceptDocument()).as("검수 결과를 실으며 개념편을 잃지 않는다").isNotNull();
    }

    @Test
    void 개념편만_만든_파일도_검수를_돈다() throws Exception {
        GeneratedDocumentFile only = DocumentBatch.conceptOnlyFile(DATE, TestDomains.OS, "m",
                item("deadlock-concept", "# 개념편\n\n개념 원고.\n"), 25L);
        Path out = write(only);
        List<DocumentEdition> seen = new CopyOnWriteArrayList<>();

        DocumentBatch.checkAndAttach(out, only, DATE, (t, c, e) -> List.of(),
                (t, c, e, earlier, prior) -> {
                    seen.add(e);
                    return List.of();
                }, List.of());

        assertThat(seen).containsExactly(DocumentEdition.CONCEPT);
        assertThat(read(out).factFindings()).isEmpty();
    }

    @Test
    void 개념편_교정본과_원고와_결과를_개념편_칸에_싣는다() throws Exception {
        Path out = write(threeEditions());
        var outcomes = new BothEditions.Three<>(
                new PolishOutcome(item("deadlock-concept", "# 개념편\n\n개념 교정 교열.\n"), true, null),
                new PolishOutcome(item("deadlock", "# 입문편\n\n입문 원고.\n"), false, "수치가 다릅니다"),
                null);

        DocumentBatch.applyPolish(out, threeEditions(), outcomes);

        GeneratedDocumentFile after = read(out);
        assertThat(after.conceptDocument().contentMd()).contains("개념 교정 교열.");
        assertThat(after.originalConceptDocument().contentMd()).contains("개념 원고.");
        assertThat(after.originalDocument()).isNull();
        assertThat(after.polishResults().concept().applied()).isTrue();
        assertThat(after.polishResults().beginner().reason()).isEqualTo("수치가 다릅니다");
        assertThat(after.advancedDocument().contentMd()).as("돌리지 않은 편은 그대로").contains("심화 원고.");
    }

    @Test
    void 개념편이_없는_날의_파일에는_개념편_칸이_생기지_않는다() throws Exception {
        GeneratedDocumentFile two = new GeneratedDocumentFile("t", DATE.toString(), "t", TestDomains.OS, "m",
                item("deadlock", "# 입문편\n\n입문 원고.\n"), null);
        Path out = write(two);

        DocumentBatch.applyPolish(out, two, new BothEditions.Three<>(null,
                new PolishOutcome(item("deadlock", "# 입문편\n\n입문 교정 교열.\n"), true, null), null));

        assertThat(Files.readString(out)).as("옛 앱이 엄격한 읽기로 흡수에 실패하지 않게")
                .doesNotContain("conceptDocument").doesNotContain("originalConceptDocument").doesNotContain("\"concept\"");
    }
}
