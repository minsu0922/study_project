package project.study.study_project.llm.review;

import org.junit.jupiter.api.Test;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.GeneratedProblemItem;
import project.study.study_project.llm.client.GeneratedProblemItem.GeneratedChoice;
import project.study.study_project.llm.review.ProblemPolisher.Edits;
import project.study.study_project.llm.review.ProblemPolisher.Edits.Edit;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProblemPolisherTest {

    private static GeneratedProblemItem item(String question) {
        return new GeneratedProblemItem(question, "", "", "해설", List.of(
                new GeneratedChoice("줄 고르기에서 타입을 본다", true, "", ""),
                new GeneratedChoice("보기 둘", false, "", ""),
                new GeneratedChoice("보기 셋", false, "", ""),
                new GeneratedChoice("보기 넷", false, "", "")), "", "제목", null, "");
    }

    private static List<GeneratedProblemItem> run(GeneratedProblemItem p, Edit... edits) {
        return new ProblemPolisher(prompt -> new Edits(List.of(edits))).polish(List.of(p), ProblemType.MULTIPLE_CHOICE);
    }

    @Test
    void onlyIntermediateAndAdvanced() {
        assertThat(ProblemPolisher.appliesTo(Difficulty.BEGINNER)).isFalse();
        assertThat(ProblemPolisher.appliesTo(Difficulty.INTERMEDIATE)).isTrue();
        assertThat(ProblemPolisher.appliesTo(Difficulty.ADVANCED)).isTrue();
    }

    @Test
    void fixesQuestionAndChoice() {
        GeneratedProblemItem p = item("상황: 요청이 400으로 끝난다.\n응답 번호로 드러나는 조치는?");
        GeneratedProblemItem out = run(p,
                new Edit(1, "응답 번호로", "상태 코드로"),
                new Edit(1, "줄 고르기에서", "핸들러를 고를 때")).get(0);
        assertThat(out.question()).isEqualTo("상황: 요청이 400으로 끝난다.\n상태 코드로 드러나는 조치는?");
        assertThat(out.choices().get(0).text()).isEqualTo("핸들러를 고를 때 타입을 본다");
        assertThat(out.choices().get(0).correct()).isTrue();
    }

    @Test
    void keepsOriginalWhenGuardedPartChanges() {
        GeneratedProblemItem p = item("상황: 요청이 400으로 끝난다.\n조치는?");
        assertThat(run(p, new Edit(1, "400으로", "404로")).get(0)).isSameAs(p);
        assertThat(run(p, new Edit(1, "상황: 요청이", "장면: 요청이")).get(0)).isSameAs(p);
        assertThat(run(p, new Edit(1, "요청이 400으로 끝난다.", "요청이 400으로\n끝난다.")).get(0)).isSameAs(p);
    }

    @Test
    void skipsAmbiguousOrMissingBefore() {
        GeneratedProblemItem p = item("보기 둘과 보기 셋 중 무엇인가?");
        assertThat(run(p, new Edit(1, "보기 둘", "X")).get(0)).isSameAs(p);
        assertThat(run(p, new Edit(1, "없는 글", "X")).get(0)).isSameAs(p);
        assertThat(run(p, new Edit(2, "무엇인가", "X")).get(0)).isSameAs(p);
    }

    @Test
    void failedCallKeepsProblems() {
        List<GeneratedProblemItem> in = List.of(item("조치는?"));
        List<GeneratedProblemItem> out = new ProblemPolisher(prompt -> { throw new IllegalStateException("x"); })
                .polish(in, ProblemType.MULTIPLE_CHOICE);
        assertThat(out).isSameAs(in);
    }
}
