package project.study.study_project.document.support;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 문서 본문에서 면접 질문 「### Q. …」과 그 답을 잘라 낸다(docs/learning/36).
 *
 * <p>답은 질문 다음 줄부터 다음 제목(#·##·###) 앞까지다. document.html이 질문 카드를 묶는
 * 규칙(H1~H3에서 끊기)과 같아야 한다. 어긋나면 문서 화면과 카드 화면의 답이 달라진다.
 * 코드 블록 안의 {@code #} 줄은 제목이 아니므로 펜스 안에서는 끊지 않는다.
 */
public final class InterviewQuestions {

    private static final Pattern QUESTION = Pattern.compile("^###\\s+Q\\.\\s+(.+)$");
    private static final Pattern HEADING = Pattern.compile("^#{1,3}\\s");

    public record QuestionAnswer(String question, String answerMd) {
    }

    private InterviewQuestions() {
    }

    public static List<QuestionAnswer> parse(String markdown) {
        List<QuestionAnswer> result = new ArrayList<>();
        if (markdown == null) {
            return result;
        }
        String question = null;
        StringBuilder answer = new StringBuilder();
        boolean inFence = false;
        for (String line : markdown.split("\\R", -1)) {
            if (line.stripLeading().startsWith("```")) {
                inFence = !inFence;
            }
            boolean heading = !inFence && HEADING.matcher(line).find();
            if (heading && question != null) {
                add(result, question, answer);
                question = null;
            }
            if (heading) {
                var m = QUESTION.matcher(line.strip());
                if (m.matches()) {
                    question = m.group(1).strip();
                    answer.setLength(0);
                }
                continue;
            }
            if (question != null) {
                answer.append(line).append('\n');
            }
        }
        if (question != null) {
            add(result, question, answer);
        }
        return result;
    }

    // 답이 빈 질문은 카드로 쓸 수 없다: 펼쳐도 볼 것이 없다
    private static void add(List<QuestionAnswer> result, String question, StringBuilder answer) {
        String text = answer.toString().strip();
        if (!text.isEmpty()) {
            result.add(new QuestionAnswer(question, text));
        }
    }
}
