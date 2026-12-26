package project.study.study_project.document.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.document.support.InterviewQuestions.QuestionAnswer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InterviewQuestionsTest {

    @Test
    @DisplayName("Q 절마다 다음 제목 앞까지를 답으로 자른다")
    void splitsEachQuestionUntilNextHeading() {
        String md = """
                ## 면접에서 이렇게 물어본다

                도입 문장.

                ### Q. 첫 질문인가?

                첫 답이다.
                둘째 줄이다.

                ### Q. 둘째 질문인가?

                둘째 답이다.

                ## 심화편 정리

                정리 문단.
                """;

        assertThat(InterviewQuestions.parse(md)).containsExactly(
                new QuestionAnswer("첫 질문인가?", "첫 답이다.\n둘째 줄이다."),
                new QuestionAnswer("둘째 질문인가?", "둘째 답이다."));
    }

    @Test
    @DisplayName("코드 블록 안의 # 줄에서는 답을 끊지 않고, 답이 빈 질문은 버린다")
    void keepsFencedHashLinesAndDropsEmptyAnswers() {
        String md = """
                ### Q. 빈 질문
                ### Q. 명령은?

                ```bash
                # 주석이다
                ls
                ```
                """;

        List<QuestionAnswer> cards = InterviewQuestions.parse(md);

        assertThat(cards).hasSize(1);
        assertThat(cards.get(0).question()).isEqualTo("명령은?");
        assertThat(cards.get(0).answerMd()).contains("# 주석이다").endsWith("```");
    }

    @Test
    @DisplayName("Q 절이 없거나 본문이 null이면 빈 목록")
    void emptyWhenNoQuestions() {
        assertThat(InterviewQuestions.parse("### 그냥 제목\n본문")).isEmpty();
        assertThat(InterviewQuestions.parse(null)).isEmpty();
    }
}
