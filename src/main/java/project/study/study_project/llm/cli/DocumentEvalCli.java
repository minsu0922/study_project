package project.study.study_project.llm.cli;

import project.study.study_project.llm.client.ClaudeCalls;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.DocumentDraftValidator;
import project.study.study_project.llm.support.DomainSettings;
import project.study.study_project.llm.support.DraftCheck;
import project.study.study_project.llm.support.TopicBrief;
import project.study.study_project.llm.support.TopicQueue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 문서 생성 프롬프트 평가(SR #488) — 고정 주제로 입문편이나 심화편 한 편을 만들어 형식 검사 결과와 분량을 잰다.
 * 교정 교열·사실 검수는 돌리지 않는다. 생성 프롬프트만 재야 전후 차이가 그 프롬프트 탓이 된다.
 * 기존 제목·태그도 넣지 않는다. 날마다 자라는 입력이라 넣으면 같은 프롬프트로도 결과가 달라진다(PromptEvalCli와 같은 이유).
 *
 * <pre>
 *   --topic-id=1148   고정 표본 주제(docs/17 「재는 흐름」). 심화편은 그 주제의 나간 입문편을 근거로 쓴다
 *   --edition=beginner|advanced   기본 beginner
 *   --label=sr488-after   보고서 꼬리표
 *   --out=eval
 * </pre>
 */
public final class DocumentEvalCli {

    private static final Path GENERATED_DIR = Path.of("generated");
    private static final Pattern GLOSSARY_SECTION = Pattern.compile("(?ms)^#{2,3}\\s+용어 한눈에\\s*$(.*?)(?=^#{1,3}\\s|\\z)");
    private static final Pattern TABLE_ROW = Pattern.compile("(?m)^\\|(?!\\s*-)(.*)\\|\\s*$");

    private DocumentEvalCli() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = BatchOptions.parseArgs(args);
        String model = BatchOptions.configuredModel(BatchOptions.readGenerationConfig());
        boolean advanced = "advanced".equals(opts.getOrDefault("edition", "beginner"));
        Long id = DocumentBatch.parseTopicId(opts.get("topic-id"));
        if (id == null) {
            throw new IllegalArgumentException("--topic-id가 필요합니다(고정 표본 주제는 docs/17 「재는 흐름」).");
        }
        TopicQueue queue = TopicQueue.read(GENERATED_DIR);
        TopicQueue.Picked picked = queue.byId(id);
        if (picked == null) {
            throw new IllegalArgumentException("주제 대기열에 " + id + "번이 없습니다.");
        }
        TopicBrief brief = TopicBrief.withBeginnerCodeExamples(TopicBrief.withTopicBoxes(TopicBrief.parse(picked.memo()),
                picked.beginnerTopicBox(), picked.advancedTopicBox()), picked.beginnerCodeExamples());
        String box = brief == null ? null : advanced ? brief.advancedTopicBox() : brief.beginnerTopicBox();
        if (box == null || box.isBlank()) {
            throw new IllegalArgumentException(id + "번 주제에 그 편의 「글의 주제」가 없습니다.");
        }
        brief = brief.withLaterTopics(queue.laterTopicsInBlock(picked));
        GeneratedDocumentFile base = DocumentBatch.baseFile(GENERATED_DIR.resolve(BatchOptions.DOCUMENT_SUBDIR), picked);
        if (advanced && (base == null || base.document() == null)) {
            throw new IllegalArgumentException(id + "번 주제의 나간 입문편이 없어 심화편을 잴 수 없습니다.");
        }

        System.out.printf("문서 평가 시작: 모델 %s, 주제 %d번 %s, %s%n", model, id, picked.topic(), advanced ? "심화편" : "입문편");
        ClaudeDocumentGenerator generator = new ClaudeDocumentGenerator(model, DomainSettings.read(GENERATED_DIR));
        GeneratedDocumentItem made = advanced
                ? generator.generateAdvanced(picked.domain(), base.document(), brief, List.of())
                : generator.generate(picked.domain(), picked.topic(), brief, List.of(), List.of(),
                        base == null ? null : base.conceptDocument());
        if (made == null || made.contentMd() == null || made.contentMd().isBlank()) {
            throw new IllegalStateException("모델이 본문을 돌려주지 않았습니다.");
        }

        List<DraftCheck> checks = DocumentDraftValidator.validate(made.title(), made.slug(), made.contentMd(), box);
        double usd = ClaudeCalls.ledger().stream()
                .mapToDouble(u -> ReviewEvalCli.usd(u.model(), u.inputTokens(), u.outputTokens(), u.webSearches(), u.batch()))
                .sum();
        String report = render(id, picked.topic(), advanced, model, made, checks, usd);
        System.out.println(report);

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String label = opts.containsKey("label") ? "-" + opts.get("label") : "";
        Path outDir = Path.of(opts.getOrDefault("out", "eval"));
        Files.createDirectories(outDir);
        Path md = outDir.resolve(stamp + "-doc-" + (advanced ? "advanced" : "beginner") + label + ".md");
        Files.writeString(md, report);
        Files.writeString(outDir.resolve(md.getFileName().toString().replace(".md", ".txt")), made.contentMd());
        System.out.println("보고서 저장: " + md + " (본문은 같은 이름의 .txt)");
    }

    /** 보고서 — 첫 줄 「측정:」이 PR 본문에 그대로 옮기는 한 줄이다. 순수 함수라 API 없이 테스트한다 */
    static String render(long topicId, String topic, boolean advanced, String model, GeneratedDocumentItem made,
                         List<DraftCheck> checks, double usd) {
        long blocking = checks.stream().filter(DraftCheck::isBlocking).count();
        int terms = glossaryRows(made.contentMd());
        StringBuilder sb = new StringBuilder();
        sb.append("측정: evalDocument %s 주제 %d — 본문 %,d자, 차단 %d·경고 %d, 용어 표 %d행, $%.2f%n%n"
                .formatted(advanced ? "심화편" : "입문편", topicId, made.contentMd().length(),
                        blocking, checks.size() - blocking, terms, usd));
        sb.append("# 문서 평가 — ").append(topic).append("\n\n");
        sb.append("- 모델: ").append(model).append("\n- 제목: ").append(made.title()).append("\n\n");
        if (checks.isEmpty()) {
            sb.append("형식 검사: 걸린 것 없음\n");
        } else {
            sb.append("| 판정 | 내용 |\n|---|---|\n");
            for (DraftCheck c : checks) {
                sb.append("| ").append(c.isBlocking() ? "차단" : "경고").append(" | ")
                        .append(c.message().replace("|", "\\|").replace("\n", " ")).append(" |\n");
            }
        }
        return sb.toString();
    }

    /** 「용어 한눈에」 표의 내용 행 수(머리 행 제외). 표가 없으면 0 */
    static int glossaryRows(String contentMd) {
        Matcher section = GLOSSARY_SECTION.matcher(contentMd);
        if (!section.find()) {
            return 0;
        }
        Matcher row = TABLE_ROW.matcher(section.group(1));
        int rows = 0;
        while (row.find()) {
            rows++;
        }
        return Math.max(0, rows - 1);
    }
}
