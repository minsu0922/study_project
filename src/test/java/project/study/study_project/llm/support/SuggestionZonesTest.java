package project.study.study_project.llm.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.llm.client.ReaderFinding;

import static org.assertj.core.api.Assertions.assertThat;

/** 제안으로 고치면 안 되는 자리 — 교정 교열의 「건드리지 않는 것」과 같다. */
class SuggestionZonesTest {

    private static final String MD = """
            # 제목

            ## 소제목

            본문 문장이다. 다음 문장이다.

            ```bash
            dig shop.example.com
            ```

            ![그림 설명](/images/docs/x.svg)

            > **결론 상자 문장이다.**

            | 용어 | 뜻 |
            |---|---|
            | 리졸버 | 대신 묻는 서버 |

            - **리졸버(resolver)** — 대신 묻는 서버다.
            """;

    private static boolean forbidden(String piece) {
        int at = MD.indexOf(piece);
        return SuggestionZones.forbidden(MD, at, at + piece.length());
    }

    @Test
    @DisplayName("본문 문장과 정의 줄의 줄표 뒤 설명은 고쳐도 된다")
    void plainSentenceAllowed() {
        assertThat(forbidden("본문 문장이다.")).isFalse();
        assertThat(forbidden("대신 묻는 서버다.")).isFalse();
    }

    @Test
    @DisplayName("소제목·제목 줄은 고치지 않는다")
    void headingForbidden() {
        assertThat(forbidden("소제목")).isTrue();
        assertThat(forbidden("제목")).isTrue();
    }

    @Test
    @DisplayName("코드 블록 안과 그림 줄은 고치지 않는다")
    void codeAndFigureForbidden() {
        assertThat(forbidden("dig shop.example.com")).isTrue();
        assertThat(forbidden("그림 설명")).isTrue();
    }

    @Test
    @DisplayName("인용 상자·표 줄은 고치지 않는다")
    void quoteAndTableForbidden() {
        assertThat(forbidden("결론 상자 문장이다.")).isTrue();
        assertThat(forbidden("대신 묻는 서버 |")).isTrue();
    }

    @Test
    @DisplayName("강조 표시를 반만 걸친 자리는 고치지 않는다 — 수락하면 ** 짝이 깨져 뒤 문장까지 굵어진다")
    void halfEmphasisForbidden() {
        String md = "DNS는 **이름을 주소로** 바꾼다. `dig` 명령을 쓴다.";
        int[] half = TextSpans.locateOnce(md, "주소로 바꾼다.").orElseThrow();
        int[] whole = TextSpans.locateOnce(md, "DNS는 이름을 주소로 바꾼다.").orElseThrow();
        int[] halfTick = TextSpans.locateOnce(md, "dig 명령을").orElseThrow();

        assertThat(SuggestionZones.forbidden(md, half[0], half[1])).isTrue();
        assertThat(SuggestionZones.forbidden(md, whole[0], whole[1])).isFalse();
        assertThat(SuggestionZones.forbidden(md, halfTick[0], halfTick[1])).isFalse();
    }

    @Test
    @DisplayName("글의 주제 같은 일반 인용 줄은 한 줄 바꾸기만 받고, 결론 상자와 지우기·여러 줄은 막는다")
    void plainQuoteAcceptsOneLineReplaceOnly() {
        String md = "> 주제 상자 문장이다.\n\n> **결론 상자 문장이다.**\n";
        int[] box = TextSpans.locateOnce(md, "주제 상자 문장이다.").orElseThrow();
        int[] conclusion = TextSpans.locateOnce(md, "결론 상자 문장이다.").orElseThrow();

        assertThat(SuggestionZones.forbidden(md, box[0], box[1], ReaderFinding.Op.REPLACE, "고친 문장이다.")).isFalse();
        assertThat(SuggestionZones.forbidden(md, box[0], box[1], ReaderFinding.Op.REPLACE, "첫 줄\n둘째 줄")).isTrue();
        assertThat(SuggestionZones.forbidden(md, box[0], box[1], ReaderFinding.Op.REPLACE, " ")).isTrue();
        assertThat(SuggestionZones.forbidden(md, box[0], box[1], ReaderFinding.Op.DELETE, "")).isTrue();
        assertThat(SuggestionZones.forbidden(md, box[0], box[1], ReaderFinding.Op.INSERT_AFTER, "덧붙임")).isTrue();
        assertThat(SuggestionZones.forbidden(md, conclusion[0], conclusion[1], ReaderFinding.Op.REPLACE, "고침")).isTrue();
    }

    @Test
    @DisplayName("용어 정의 줄의 앞부분(줄표까지)은 고치지 않는다")
    void definitionHeadForbidden() {
        assertThat(forbidden("리졸버(resolver)")).isTrue();
    }
}
