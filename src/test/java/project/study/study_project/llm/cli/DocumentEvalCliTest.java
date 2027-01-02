package project.study.study_project.llm.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.support.DraftCheck;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentEvalCliTest {

    private static final String BODY = """
            ## 본론
            내용

            ## 용어 한눈에
            | 용어 | 뜻 |
            |---|---|
            | 세그먼트 | TCP가 보내는 한 덩어리 |
            | 버퍼 | 받은 바이트를 모아 두는 곳 |

            ## 정리
            | 표 | 밖 |
            """;

    @Test
    @DisplayName("용어 표 행 수는 머리 행과 구분 줄을 빼고, 다음 절의 표는 세지 않는다")
    void countsGlossaryRows() {
        assertThat(DocumentEvalCli.glossaryRows(BODY)).isEqualTo(2);
        assertThat(DocumentEvalCli.glossaryRows("## 본론\n표 없음\n")).isZero();
    }

    @Test
    @DisplayName("보고서 첫 줄은 PR 본문에 옮길 「측정:」 한 줄이다")
    void firstLineIsMeasurement() {
        GeneratedDocumentItem item = new GeneratedDocumentItem("제목", "slug", BODY, List.of());
        List<DraftCheck> checks = List.of(new DraftCheck(DraftCheck.Severity.WARNING, "길다"));

        String report = DocumentEvalCli.render(1148, "TCP 메시지 경계", false, "m", item, checks, 0.42);

        assertThat(report.lines().findFirst().orElseThrow())
                .isEqualTo("측정: evalDocument 입문편 주제 1148 — 본문 %,d자, 차단 0·경고 1, 용어 표 2행, $0.42"
                        .formatted(BODY.length()));
    }
}
