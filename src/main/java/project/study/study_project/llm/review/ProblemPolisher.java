package project.study.study_project.llm.review;

import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import lombok.extern.slf4j.Slf4j;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.ClaudeCalls;
import project.study.study_project.llm.client.GeneratedProblemItem;
import project.study.study_project.llm.client.GeneratedProblemItem.GeneratedChoice;
import project.study.study_project.llm.client.Prompts;
import project.study.study_project.llm.support.ProblemItemRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 중급·고급 문제의 질문과 보기 글을 교정 교열한다(SR #457). 배치가 파일을 쓰기 전에 부른다.
 * 해설은 뒤 검수의 편집 단계가 고치므로 건드리지 않는다.
 */
@Slf4j
public class ProblemPolisher {

    static final String PROMPT = Prompts.load("problem-polish/system.txt");
    private static final long MAX_TOKENS = 16_000L;
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern BACKTICK = Pattern.compile("`[^`]*`");
    private static final Pattern LINE_HEAD = Pattern.compile("^([^:\\s][^:]{0,7}):", Pattern.MULTILINE);

    @JsonClassDescription("교정 교열로 고친 곳 목록")
    public record Edits(
            @JsonPropertyDescription("고친 곳. 문제 순서대로. 고칠 곳이 없으면 빈 목록")
            List<Edit> edits
    ) {
        public record Edit(
                @JsonPropertyDescription("고친 문제의 번호(1부터)")
                int problemNo,
                @JsonPropertyDescription("그 문제의 질문이나 보기에서 고칠 부분을 한 글자도 바꾸지 않고 옮긴 글. 그 문제 안에서 한 번만 나와야 한다")
                String before,
                @JsonPropertyDescription("before 자리에 넣을 고친 글")
                String after
        ) {
        }
    }

    private final Function<String, Edits> caller;

    public ProblemPolisher(String model) {
        // 사고는 켜지 않는다. 문서 교정 교열과 같은 이유다: 문장만 고치는 일이라 출력 요금만 는다
        this.caller = prompt -> {
            StructuredMessageCreateParams<Edits> params = MessageCreateParams.builder()
                    .model(model).maxTokens(MAX_TOKENS).system(PROMPT)
                    .outputConfig(Edits.class).addUserMessage(prompt).build();
            return ClaudeCalls.create("문제 교정 교열", params).value();
        };
    }

    /** 테스트용 */
    ProblemPolisher(Function<String, Edits> caller) {
        this.caller = caller;
    }

    public static boolean appliesTo(Difficulty difficulty) {
        return difficulty == Difficulty.INTERMEDIATE || difficulty == Difficulty.ADVANCED;
    }

    /** 실패하면 원래 목록을 돌려준다. 교정 교열은 덧붙이는 단계라 배치를 멈출 일이 아니다 */
    public List<GeneratedProblemItem> polish(List<GeneratedProblemItem> problems, ProblemType fileType) {
        Edits edits;
        try {
            edits = caller.apply(buildPrompt(problems));
        } catch (RuntimeException e) {
            log.warn("문제 교정 교열 실패 — 원래 글로 저장합니다: {}", e.getMessage());
            return problems;
        }
        return edits == null || edits.edits() == null ? problems : apply(problems, edits.edits(), fileType);
    }

    static String buildPrompt(List<GeneratedProblemItem> problems) {
        StringBuilder sb = new StringBuilder("아래 문제들을 교정 교열하라.\n");
        for (int i = 0; i < problems.size(); i++) {
            GeneratedProblemItem p = problems.get(i);
            sb.append("\n# 문제 ").append(i + 1).append("\n## 질문\n").append(p.question()).append('\n');
            List<GeneratedChoice> choices = p.choices() == null ? List.of() : p.choices();
            if (!choices.isEmpty()) {
                sb.append("## 보기\n");
                for (GeneratedChoice c : choices) {
                    sb.append("- ").append(c.text()).append('\n');
                }
            }
        }
        return sb.toString();
    }

    /** 문제마다 고친 곳을 끼우고, 지켜야 할 것이 바뀐 문제는 원래 글로 되돌린다 */
    static List<GeneratedProblemItem> apply(List<GeneratedProblemItem> problems, List<Edits.Edit> edits,
                                            ProblemType fileType) {
        List<GeneratedProblemItem> out = new ArrayList<>(problems);
        int changed = 0;
        for (int i = 0; i < problems.size(); i++) {
            GeneratedProblemItem original = problems.get(i);
            GeneratedProblemItem polished = original;
            for (Edits.Edit e : edits) {
                if (e != null && e.problemNo() == i + 1) {
                    polished = applyOne(polished, e.before(), e.after());
                }
            }
            if (polished == original) {
                continue;
            }
            String broken = brokenRule(original, polished, fileType);
            if (broken != null) {
                log.info("문제 교정 교열: {}번은 {} — 원래 글을 씁니다", i + 1, broken);
                continue;
            }
            out.set(i, polished);
            changed++;
        }
        log.info("문제 교정 교열: {}개 중 {}개를 고쳤습니다", problems.size(), changed);
        return out;
    }

    /** before가 질문과 보기를 통틀어 정확히 한 번 나올 때만 바꾼다. 아니면 그대로 */
    static GeneratedProblemItem applyOne(GeneratedProblemItem p, String before, String after) {
        if (before == null || before.isEmpty() || before.contains("\n") || after == null) {
            return p;
        }
        List<GeneratedChoice> choices = p.choices() == null ? List.of() : p.choices();
        int hits = count(p.question(), before);
        for (GeneratedChoice c : choices) {
            hits += count(c.text(), before);
        }
        if (hits != 1) {
            return p;
        }
        if (count(p.question(), before) == 1) {
            return p.withQuestion(p.question().replace(before, after));
        }
        List<GeneratedChoice> next = new ArrayList<>(choices);
        for (int k = 0; k < next.size(); k++) {
            GeneratedChoice c = next.get(k);
            if (count(c.text(), before) == 1) {
                next.set(k, new GeneratedChoice(c.text().replace(before, after), c.correct(), c.rationale(), c.matchText()));
            }
        }
        return p.withExplanationAndChoices(p.explanation(), next);
    }

    /** 고친 글이 지켜야 할 것을 어겼으면 무엇을 어겼는지, 아니면 null */
    static String brokenRule(GeneratedProblemItem before, GeneratedProblemItem after, ProblemType fileType) {
        String a = textOf(before);
        String b = textOf(after);
        if (!all(DIGITS, a).equals(all(DIGITS, b))) {
            return "수치가 바뀜";
        }
        if (!all(BACKTICK, a).equals(all(BACKTICK, b))) {
            return "백틱 글자가 바뀜";
        }
        if (before.question().lines().count() != after.question().lines().count()
                || !all(LINE_HEAD, before.question()).equals(all(LINE_HEAD, after.question()))) {
            return "질문의 줄이나 줄 머리가 바뀜";
        }
        String defect = ProblemItemRule.defectOf(after, after.typeOr(fileType));
        return defect == null ? null : "규약에 걸림(" + defect + ")";
    }

    private static String textOf(GeneratedProblemItem p) {
        StringBuilder sb = new StringBuilder(Objects.toString(p.question(), ""));
        if (p.choices() != null) {
            p.choices().forEach(c -> sb.append('\n').append(c.text()));
        }
        return sb.toString();
    }

    private static List<String> all(Pattern pattern, String text) {
        List<String> out = new ArrayList<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    private static int count(String text, String part) {
        if (text == null) {
            return 0;
        }
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            n++;
        }
        return n;
    }
}
