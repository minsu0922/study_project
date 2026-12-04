package project.study.study_project.llm.client;

import org.junit.jupiter.api.Test;
import project.study.study_project.TestDomains;
import project.study.study_project.llm.support.ConceptMaterials;
import project.study.study_project.llm.support.TopicBrief;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 개념편 프롬프트와 입문편의 개념편 입력(설계 2026-12-03). API는 부르지 않는다. */
class ClaudeDocumentGeneratorConceptTest {

    private final ClaudeDocumentGenerator generator = new ClaudeDocumentGenerator("claude-opus-5");

    private static final TopicBrief BRIEF = TopicBrief.withConceptTopicBox(
            TopicBrief.withTopicBoxes(TopicBrief.parse("""
                    핵심 개념: TCP 연결
                    다루지 않을 것: 연결 종료
                    개념편 다루지 않을 것: 세 신호의 이름
                    직접 확인: netstat
                    """), "입문편 상자 글.", "심화편 상자 글."),
            "개념편 상자 글.");

    private static final GeneratedDocumentItem CONCEPT = new GeneratedDocumentItem(
            "TCP 연결 수립", "tcp-handshake-concept",
            "# TCP 연결 수립\n\n## 개념 정의 — 무전기\n\n무전기 비유 본문.\n", List.of("network"));

    @Test
    void 필수_절이_개념편_프롬프트에_있다() {
        assertThat(ClaudeDocumentGenerator.CONCEPT_REQUIRED_SECTIONS)
                .allSatisfy(section -> assertThat(ClaudeDocumentGenerator.CONCEPT_SYSTEM_PROMPT).contains(section));
    }

    @Test
    void 본문_절로_개념편을_가린다() {
        assertThat(ClaudeDocumentGenerator.editionOf(CONCEPT.contentMd())).isEqualTo(DocumentEdition.CONCEPT);
        assertThat(ClaudeDocumentGenerator.editionOf("# 제목\n\n개념 정의를 문장으로 쓴 입문편\n"))
                .isEqualTo(DocumentEdition.BEGINNER);
        assertThat(ClaudeDocumentGenerator.editionOf("## 개념 정의 — x\n## 어떤 때 통하지 않는가\n"))
                .as("심화편 표지가 먼저다").isEqualTo(DocumentEdition.ADVANCED);
        assertThat(ClaudeDocumentGenerator.requiredSections(DocumentEdition.CONCEPT))
                .isSameAs(ClaudeDocumentGenerator.CONCEPT_REQUIRED_SECTIONS);
    }

    @Test
    void 개념편_프롬프트에_개념편_글과_칸만_싣는다() {
        String prompt = generator.buildConceptPrompt(TestDomains.NETWORK, "TCP 연결", BRIEF, List.of(), List.of(),
                ClaudeDocumentGenerator.ConceptRequest.EMPTY);

        assertThat(prompt).contains("개념편 상자 글.").doesNotContain("입문편 상자 글.").doesNotContain("심화편 상자 글.")
                .contains("다루지 않을 것: 세 신호의 이름").contains("직접 확인: netstat")
                .doesNotContain("[코스 앞 글]").doesNotContain("[이미 쓴 비유와 화면]");
    }

    @Test
    void 앞_역_개념편을_코스_앞_글과_이미_쓴_비유로_싣는다() {
        var before = new ConceptMaterials.Material(3, "포트 번호", List.of("포트(port, 문 번호)"), "장면. 아파트 호수", "1. cmd를 연다.");
        var after = new ConceptMaterials.Material(9, "멱등성", List.of(), "장면. 자판기 버튼", null);
        var req = new ClaudeDocumentGenerator.ConceptRequest("tcp-handshake", "TCP 연결 수립",
                List.of(before), List.of(before, after));

        String prompt = generator.buildConceptPrompt(TestDomains.NETWORK, "TCP 연결", BRIEF, List.of(), List.of(), req);

        assertThat(prompt).contains("기본 slug: tcp-handshake")
                .contains("\"TCP 연결 수립\"")
                .contains("[코스 앞 글]\n- 3단계: 포트 번호 — 새 용어: 포트(port, 문 번호)")
                .contains("비유: 장면. 아파트 호수").contains("직접 확인: 1. cmd를 연다.")
                .contains("9단계 멱등성").contains("비유: 장면. 자판기 버튼");
    }

    @Test
    void 개념편이_없으면_입문편_요청은_그대로다() {
        String plain = generator.buildPrompt(TestDomains.NETWORK, "TCP 연결", BRIEF, List.of("[네트워크] 옛 글"), List.of("tcp"));

        assertThat(plain).doesNotContain("[개념편").doesNotContain("개념편 상자 글.");
    }

    @Test
    void 입문편에_개념편_전문과_바뀌는_지시를_붙인다() {
        String block = ClaudeDocumentGenerator.conceptBlock(CONCEPT, "tcp-handshake");

        assertThat(block).contains("[개념편 — 독자가 먼저 읽은 글]")
                .contains("이 글의 제목(title)은 반드시 \"TCP 연결 수립\"다")
                .contains("slug는 반드시 \"tcp-handshake\"다")
                .contains("\"## 바탕이 되는 개념\"").contains("\"## 무엇이고 왜 필요한가\"")
                .contains("--- 개념편 시작 ---\n# TCP 연결 수립").contains("무전기 비유 본문.\n--- 개념편 끝 ---");
    }

    @Test
    void 제목과_slug를_정해_둔_값으로_맞춘다() {
        GeneratedDocumentItem model = new GeneratedDocumentItem("모델이 지은 제목", "tcp-handshake",
                "# 모델이 지은 제목\n\n본문\n", List.of());

        GeneratedDocumentItem out = ClaudeDocumentGenerator.withIdentity(model, "TCP 연결 수립", "tcp-handshake-concept");

        assertThat(out.title()).isEqualTo("TCP 연결 수립");
        assertThat(out.slug()).isEqualTo("tcp-handshake-concept");
        assertThat(out.contentMd()).startsWith("# TCP 연결 수립\n").contains("본문");
    }
}
