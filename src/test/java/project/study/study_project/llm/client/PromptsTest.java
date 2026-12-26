package project.study.study_project.llm.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptsTest {

    private static final Path DIR = Path.of("src/main/resources/prompts");

    @Test
    @DisplayName("프롬프트 파일은 모두 줄바꿈으로 끝난다. 읽을 때 떼는 줄바꿈이 없으면 마지막 글자가 잘린다")
    void everyFileEndsWithNewline() throws Exception {
        List<Path> files;
        try (Stream<Path> s = Files.walk(DIR)) {
            files = s.filter(Files::isRegularFile).toList();
        }
        assertThat(files).isNotEmpty();
        for (Path f : files) {
            String text = Files.readString(f, StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertThat(text).as(f.toString()).endsWith("\n");
            String rel = DIR.relativize(f).toString().replace('\\', '/');
            assertThat(Prompts.load(rel)).as(rel).isNotBlank().doesNotContain("\r");
        }
    }

    @Test
    @DisplayName("프롬프트를 쓰는 클래스가 모두 뜬다. 경로가 틀리면 여기서 깨진다")
    void constantsLoad() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT).isNotBlank();
        assertThat(ClaudeProblemGenerator.BEGINNER_EXAMPLE).isNotBlank();
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT).isNotBlank();
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT).isNotBlank();
        assertThat(ClaudeCodeProblemGenerator.SYSTEM_PROMPT).contains(ClaudeCodeProblemGenerator.DIFFICULTY_GUIDE);
        assertThat(ClaudeCodeProblemReviewer.SOLVE_PROMPT).endsWith(ClaudeCodeProblemGenerator.DIFFICULTY_GUIDE);
        assertThat(ClaudeDocumentFactChecker.WEB_SEARCH_RULE).doesNotContain("%d");
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT).contains("내용은 그대로");
    }

    @Test
    @DisplayName("코드 문제 해설은 규칙 → 실제 값으로 따라가는 실행 흐름 → 정답 확인 순서로 쓰라고 시킨다")
    void codeExplanationAsksForWalkthrough() {
        assertThat(ClaudeCodeProblemGenerator.SYSTEM_PROMPT)
                .contains("1. 규칙:", "2. 실행 흐름:", "3. 정답 확인:")
                .contains("\"N행 문장: 그때의 실제 값 → 일어나는 일 → 결과\"")
                .contains("첫 줄에 한 문장으로", "답을 가르는 걸음만", "rationale에만 적는다");
    }

    @Test
    @DisplayName("코드 고치기 질문은 화면이 칸으로 그리는 조건·증상 줄로 나누라고 시킨다")
    void codeFixQuestionAsksForRows() {
        assertThat(ClaudeCodeProblemGenerator.SYSTEM_PROMPT)
                .contains("조건: \"2\"를 출력해야 한다.", "증상: 지금은 \"1\"을 출력한다.");
    }

    @Test
    @DisplayName("없는 파일은 경로를 담아 실패한다")
    void missingFile() {
        assertThatThrownBy(() -> Prompts.load("nope/none.txt"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("prompts/nope/none.txt");
    }
}
