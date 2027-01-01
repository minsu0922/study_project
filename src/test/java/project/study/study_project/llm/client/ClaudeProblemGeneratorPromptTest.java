package project.study.study_project.llm.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.TestDomains;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.domainsetting.support.DefaultDomains;
import project.study.study_project.llm.support.DocumentEditionRule;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.domainsetting.support.DomainEntry;
import project.study.study_project.domainsetting.support.DomainHints;
import project.study.study_project.llm.support.ProblemItemRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 문제 생성 프롬프트 조립 테스트 — 2단계 근거 문서 부분(docs/15).
 *
 * <p><b>Claude를 부르지 않는다.</b> 검증 대상은 "모델이 좋은 문제를 내는가"가 아니라
 * <b>우리가 준 재료가 실제로 프롬프트에 실리는가</b>다.
 *
 * <p>이 테스트가 지키는 것은 2단계 전체가 <b>조용히 무력해지는</b> 실패다. 근거 문서를 찾아
 * 읽는 데까지 성공해 놓고 프롬프트에 안 실으면, 모델은 그냥 평소처럼 자기 지식으로 문제를
 * 만들고 파일에는 {@code documentSlug}가 멀쩡히 박힌다 — 화면에는 "근거 문서: xss-and-csrf"
 * 링크까지 뜬다. 겉으로는 완벽히 동작하는데 실제로는 문서와 아무 상관 없는 문제인 상태다.
 */
class ClaudeProblemGeneratorPromptTest {

    private final ClaudeProblemGenerator generator = new ClaudeProblemGenerator("claude-opus-5");

    private static final SourceDocument DOC = new SourceDocument(
            "xss-and-csrf", "XSS와 CSRF — 브라우저를 믿으면 생기는 일",
            "# XSS와 CSRF\n\n## 왜 필요한가\n서버는 요청을 보낸 게 진짜 그 사용자인지 볼 수 없다.");

    /** 중급이 평소 읽는 심화편 본문. 실패 조건 절이 있어야 심화편으로 읽힌다 */
    private static final SourceDocument ADVANCED_DOC = new SourceDocument(
            "xss-and-csrf-advanced", DOC.title(), DOC.contentMd() + "\n\n## 어떤 때 통하지 않는가\n토큰이 새면 막지 못한다.");

    @Test
    @DisplayName("근거 문서를 주면 본문 전문이 프롬프트에 실린다 — 안 실으면 모델은 평소대로 지어낸다")
    void includesSourceDocumentBody() {
        String prompt = prompt(Difficulty.BEGINNER, DOC);

        assertThat(prompt).contains("[근거 문서]");
        assertThat(prompt).as("제목만이 아니라 본문이 통째로 들어가야 한다")
                .contains("서버는 요청을 보낸 게 진짜 그 사용자인지 볼 수 없다");
        assertThat(prompt).contains(DOC.title());
    }

    @Test
    @DisplayName("'문서에 없는 것을 묻지 마라'와 '베껴 쓰지 마라'가 함께 실린다 — 한쪽만 있으면 반대쪽으로 망가진다")
    void constrainsToDocumentWithoutCopying() {
        String prompt = prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC);

        assertThat(prompt).as("범위를 닫지 않으면 학습자가 문서를 읽고도 못 푸는 문제가 나온다")
                .contains("문서에 없는 사실을 끌어와 문제를 내지 마라");
        assertThat(prompt).as("범위만 닫으면 이번엔 문장을 베껴 빈칸을 뚫는 문제가 나온다")
                .contains("그대로 베껴 빈칸을 뚫는 식은 금지");
    }

    /**
     * 같은 문서로 사흘 연속 문제를 만드는 구조라, 난이도 지시가 같으면 사흘 내내 비슷한 문제가 나온다.
     * 문서의 어느 층을 캘지가 난이도마다 실제로 달라야 그 사고를 막는다.
     */
    @Test
    @DisplayName("난이도마다 문서에서 캐낼 부분이 다르다 — 같으면 사흘 내내 비슷한 문제가 나온다")
    void picksDifferentPartOfDocumentPerDifficulty() {
        String beginner = prompt(Difficulty.BEGINNER, DOC);
        String intermediate = prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC);
        String advanced = prompt(Difficulty.ADVANCED, DOC);

        assertThat(beginner).contains("정의·역할 부분");
        assertThat(intermediate).contains("왜 이렇게 설계됐는가");
        assertThat(advanced).as("문서에 면접 질문 절을 넣어 둔 것이 여기서 회수된다")
                .contains("면접에서 이렇게 물어본다");

        assertThat(List.of(beginner, intermediate, advanced))
                .as("세 프롬프트가 서로 달라야 한다").doesNotHaveDuplicates();
    }

    /**
     * <b>난이도 지시가 가리키는 절이 실제로 있는 절인지</b> 본다.
     *
     * <p>2026-08-15에 실제로 어긋나 있었다. 고급이 "문서의 '실무에서 터지는 지점과 한계' 절"을
     * 지목했는데 그런 이름의 절은 문서에 없었다 — 실제 고급 재료는 {@code ## 언제 깨지는가}다.
     * 같은 날 {@code ## 실무에서는 이렇게 쓴다}를 신설하면서, 없는 이름을 가리키던 지시가
     * <b>비슷한 이름의 엉뚱한 절</b>을 가리키게 되어 더 나빠졌다.
     *
     * <p>이런 어긋남은 조용하다. 문제는 정상적으로 생성되고 스키마도 통과하며, 며칠 뒤
     * "고급인데 왜 쉽지?"로만 드러난다. 원인이 두 파일에 흩어진 문자열이라 되짚기도 어렵다.
     * 그래서 절 이름을 {@link ClaudeProblemGenerator#SOURCE_SECTIONS} 한 곳으로 모으고,
     * 그 이름들이 <b>문서 생성 프롬프트가 실제로 시키는 제목</b>인지 여기서 대조한다.
     */
    @Test
    @DisplayName("난이도 지시가 가리키는 절이 문서에 실제로 있는 절이다 — 없는 절을 지목해도 조용히 지나간다")
    void difficultyFocusPointsAtRealSections() {
        assertThat(prompt(Difficulty.BEGINNER, DOC))
                .as("초급 재료는 정의·용어 절이다")
                .contains("## 무엇인가");
        assertThat(prompt(Difficulty.ADVANCED, DOC))
                .as("고급 재료는 실패 조건 절이다 — 여기가 어긋나 고급 날 재료가 마를 뻔했다")
                .contains("## 어떤 때 통하지 않는가")
                .contains("## 면접에서 이렇게 물어본다")
                .as("옛 이름도 함께 지목해야 2026-09-16 이전 문서에서 <지목한 절이 없는> 상태가 안 된다")
                .contains(ClaudeDocumentGenerator.LEGACY_FAILURE_MODE_SECTION);
        assertThat(prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC))
                .as("중급 재료는 2026-09-14부터 심화편의 적용 절이다. 뒤의 둘은 심화편이 없는 "
                        + "옛 문서로 떨어질 때 쓰는 입문편 절이라 함께 지목한다")
                .contains("## 실무에서 어디에 나타나는가")
                .contains("### 왜 이렇게 설계됐는가")
                .contains("## 실무에서는 이렇게 쓴다")
                .as("옛 이름도 함께 지목한다 — 고급과 같은 이유다")
                .contains(ClaudeDocumentGenerator.LEGACY_REAL_WORLD_SECTION);
    }

    @Test
    @DisplayName("심화편 없이 입문편을 읽는 중급은 입문편 두 자리만 지목하고 본론을 막는다(SR #435)")
    void beginnerOnlyIntermediateFocus() {
        String prompt = prompt(Difficulty.INTERMEDIATE, DOC);

        assertThat(prompt).contains("입문편 한 편뿐이다")
                .contains("### 왜 이렇게 설계됐는가").contains("## 실무에서는 이렇게 쓴다")
                .contains("초급 문제가 쓰므로 묻지 마라")
                .as("없는 심화편 절과 '가져온 부분'을 가리키면 모델이 아무 데나 캔다")
                .doesNotContain("## 실무에서 어디에 나타나는가").doesNotContain("입문편에서 가져온 부분에 있다");
    }

    /**
     * 지목한 절 이름이 <b>문서 생성 프롬프트가 실제로 시키는 제목</b>인지 — 이게 진짜 안전장치다.
     *
     * <p>위 테스트는 "프롬프트 문장 안에 그 글자가 들어갔나"만 본다. 그건 {@code sourceFocus}가
     * 스스로를 확인하는 것이라, 두 파일이 갈라지는 원래 사고는 못 잡는다.
     * 문서 쪽 프롬프트에 대조해야 <b>문서에 존재할 수 없는 절을 지목하는 상태</b>가 걸린다.
     *
     * <p>{@code REQUIRED_SECTIONS}가 아니라 시스템 프롬프트에 대조하는 이유:
     * 중급이 지목하는 {@code ### 왜 이렇게 설계됐는가}는 본론 안의 소제목이라
     * 필수 절 목록에는 없다. 두 종류를 모두 덮으려면
     * "그 제목을 쓰라고 시키는 곳" 하나에 대조하는 것이 맞다.
     *
     * <p><b>2026-09-03: 대조 상대가 난이도마다 갈린다.</b> 문서가 입문편·심화편 두 편이 되면서
     * 초급·중급은 입문편 프롬프트, 고급은 심화편 프롬프트가 절을 시킨다. 이 대응이 이번 분할의
     * 전제이자 <b>가장 조용히 깨질 수 있는 부분</b>이다 — 절 하나를 반대편으로 옮기면
     * 그 난이도가 매 주기 폴백으로 떨어지는데, 로그를 보지 않으면 며칠 뒤 문제를 읽고서야 안다.
     */
    /**
     * 2026-09-16 이전 문서가 쓰던 절 이름 — 새 프롬프트는 이 이름을 시키지 않는다.
     * 그래도 {@code SOURCE_SECTIONS}에는 남아 있어야 이미 나간 문서 14편으로 계속 출제할 수 있다.
     */
    private static final List<String> LEGACY_SECTIONS = ClaudeDocumentGenerator.LEGACY_SECTIONS;

    @Test
    @DisplayName("지목한 절 이름을 그 난이도가 쓰는 편의 프롬프트가 실제로 시킨다")
    void sourceSectionsExistInDocumentPrompt() {
        assertThat(ClaudeProblemGenerator.SOURCE_SECTIONS)
                .as("세 난이도 모두 캘 곳이 정해져 있어야 한다")
                .containsOnlyKeys(Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.ADVANCED);

        ClaudeProblemGenerator.SOURCE_SECTIONS.forEach((difficulty, sections) -> {
            assertThat(sections).as("%s가 캘 절이 하나도 없다", difficulty).isNotEmpty();

            // 어느 편에서든 시키기만 하면 그 절은 문서에 생긴다. 중급은 두 편에 걸쳐 있어
            // (평소엔 심화편, 심화편 없는 옛 문서면 입문편) 한 편에만 대조하면 거짓 실패가 난다.
            //
            // 옛 이름 둘은 일부러 뺀다. 2026-09-16에 이름을 바꾸면서 <새 문서에는 안 나오지만
            // 이미 나간 문서에는 있는> 이름이 생겼다. 프롬프트가 그걸 다시 시키면 두 이름이
            // 한 문서에 섞여 편 판정이 흔들리므로, "프롬프트가 시키지 않는 것"이 옳은 상태다.
            assertThat(sections).filteredOn(section -> !LEGACY_SECTIONS.contains(section))
                    .allSatisfy(section ->
                            assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT
                                    + ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT
                                    + ClaudeDocumentGenerator.CONCEPT_SYSTEM_PROMPT)
                                    .as("%s가 지목한 '%s'를 어느 편의 프롬프트도 시키지 않는다 — 문서에 그 절이 안 생긴다",
                                            difficulty, section)
                                    .contains(section));

            // 옛 이름은 <맨 뒤>에만 올 수 있다. sourceFocus가 get(0)·get(1)·get(2)로 자리를
            // 꺼내 쓰므로, 앞에 끼어들면 "주 재료"라고 소개하는 자리에 옛 이름이 들어간다.
            assertThat(sections.stream().filter(LEGACY_SECTIONS::contains).toList())
                    .as("%s의 옛 이름이 목록 맨 뒤에 있지 않다 — sourceFocus의 자리 뜻이 어긋난다", difficulty)
                    .allSatisfy(legacy ->
                            assertThat(sections.indexOf(legacy)).isEqualTo(sections.size() - 1));

            // 위 검사만으로는 <반대편 절을 지목하는> 원래 사고를 못 잡는다. 그래서 목록의
            // 첫 절이 editionFor가 고르는 편에 실제로 있는지를 따로 못 박는다 — 평소 경로다.
            String primaryEdition = difficulty == Difficulty.BEGINNER
                    ? ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT
                    : ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT;
            assertThat(primaryEdition)
                    .as("%s가 평소 근거로 삼는 편(editionFor)의 프롬프트가 첫 절 '%s'를 시키지 않는다",
                            difficulty, sections.get(0))
                    .contains(sections.get(0));
        });
    }

    /**
     * 두 편의 필수 절 이름이 <b>하나도 겹치지 않는지</b>(2026-09-03).
     *
     * <p>겹치면 {@code DraftGeneratorCli.hasMaterialFor}가 고급 재료를 입문편에서도 찾아내
     * 잘못된 편으로 문제를 만들고, {@code ClaudeDocumentGenerator.editionOf}의 편 판정도
     * 함께 무너진다. 둘 다 예외 없이 조용히 어긋나는 종류라 여기서 못 박는다.
     */
    @Test
    @DisplayName("입문편과 심화편의 필수 절 이름이 겹치지 않는다 — 겹치면 어느 편을 근거로 썼는지 가릴 수 없다")
    void editionsDoNotShareSectionNames() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_REQUIRED_SECTIONS)
                .as("겹치는 절이 있으면 편 판정과 재료 판정이 동시에 무너진다")
                .doesNotContainAnyElementsOf(ClaudeDocumentGenerator.ADVANCED_REQUIRED_SECTIONS
                        .stream().filter(s -> !s.equals("## 핵심 요약")).toList());
    }

    @Test
    @DisplayName("근거 문서가 없으면 그 블록 자체를 넣지 않는다 — 빈 제목만 남으면 토큰 낭비이고 혼란스럽다")
    void omitsBlockWhenNoSourceDocument() {
        String prompt = prompt(Difficulty.BEGINNER, null);

        assertThat(prompt).doesNotContain("[근거 문서]");
        assertThat(prompt).doesNotContain("이번 난이도에서 쓸 부분");
        // 근거가 없어도 기본 조건은 그대로 실려야 한다
        assertThat(prompt).contains("분야:").contains("난이도:").contains("유형:");
    }

    /**
     * 근거 인용({@code sourceQuote})이 없으면 {@code SourceQuoteRule}이 잴 것이 없다.
     * 스키마 필드만 만들어 두고 프롬프트가 침묵하면, 모델은 필수 필드를 아무 값으로나 채우고
     * 검증기는 그 값을 진짜 인용으로 취급한다 — 검사기가 있는데 아무것도 못 잡는 상태가 된다.
     */
    @Test
    @DisplayName("근거 문서를 주면 원문 인용을 요구한다 — 인용이 없으면 '문서에서 냈는가'를 잴 수 없다")
    void requiresVerbatimQuoteWhenSourceDocumentGiven() {
        String prompt = prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC);

        assertThat(prompt).contains("[근거 인용]").contains("sourceQuote");
        assertThat(prompt).as("요약을 허용하면 문자열 대조가 성립하지 않아 검사가 통째로 무력해진다")
                .contains("그대로 복사해 옮긴다");
        assertThat(prompt).as("어느 절에서 캘지를 인용에도 걸어 둬야 8/14의 재료 선점이 잡힌다")
                .contains("다른 난이도가 쓸 절");
    }

    /**
     * 폴백으로 도는 날의 반대편. {@code sourceQuote}는 스키마상 필수라 모델이 무엇이든 채우는데,
     * 근거가 없는 날에 지어낸 인용이 들어오면 <b>"근거 없음"과 "근거를 지어냄"이 구분되지 않는다</b>.
     */
    @Test
    @DisplayName("근거 문서가 없으면 인용을 비우라고 말한다 — 지어낸 인용은 없느니만 못하다")
    void asksForEmptyQuoteWhenNoSourceDocument() {
        String prompt = prompt(Difficulty.BEGINNER, null);

        assertThat(prompt).contains("sourceQuote는 빈 문자열");
    }

    /* ── 시스템 프롬프트의 품질 규칙 ─────────────────────────────
     * 아래 테스트들은 문구의 좋고 나쁨을 재지 않는다. 규칙이 <조용히 사라지는 것>을 막는다.
     * 프롬프트에서 한 줄이 빠져도 예외가 나지 않고 문서·문제는 멀쩡히 생성되므로,
     * 증상은 며칠 뒤 품질로만 나타난다 — 그때는 원인을 프롬프트로 되짚기가 어렵다. */

    /**
     * <b>8/14 사고를 프롬프트 쪽에서 막는 규칙.</b> 5개를 요청했는데 3개가 왔고 그중 하나가
     * 지문이 빈 껍데기였다. 코드는 그 뒤에 고쳤지만 프롬프트는 침묵하고 있었다 —
     * 모델 입장에서는 재료가 마르면 껍데기로 개수를 맞추는 것이 지시를 지키는 길이다.
     *
     * <p>우리 파이프라인에서는 정반대가 낫다. 적게 오는 것은 수확량 점검이 자동으로 잡고,
     * 억지 문제는 사람이 읽어야 걸러진다. 그래서 <b>탐지 가능한 실패</b> 쪽으로 유도한다.
     *
     * <p><b>2026-09-19 — 빈 자리를 <이유와 함께> 두라고 바꿨다.</b> 지문이 빈 자리는 09-13부터
     * 자동으로 걷어내므로(DraftGeneratorCli.dropBlankQuestions) 더 이상 사람이 읽을 몫이 아니다.
     * 그런데 걷어내고 나면 "왜 모자랐는가"가 남지 않아, 고급이 네 주기 연속 모자란 원인을
     * 가를 수 없었다. 이제 빈 자리는 탐지 가능한 실패이자 <b>이유를 싣는 자리</b>다.
     * 여기서 지키는 것은 셋 — 억지로 만들지 말 것, 빈 자리에 이유를 적을 것, 그 이유가 뭉뚱그려지지 않을 것.
     */
    @Test
    @DisplayName("재료가 모자라면 억지로 만들지 말고 빈 자리에 이유를 적으라고 말한다")
    void tellsModelToLeaveReasonedGapsRatherThanFillers() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[개수를 채우지 못할 때]")
                .as("개수를 강요하면 억지 문제가 나온다 — 실제로 그렇게 났다")
                .contains("만들 수 있는 만큼만 내라")
                .as("빈 자리마다 이유를 남겨야 무엇을 고칠지 고를 수 있다")
                .contains("skipReason에 왜 못 만들었는지")
                .as("'재료 부족' 한마디로는 절을 넓힐지 요청 수를 낮출지 가를 수 없다")
                .contains("뭉뚱그리지 말고");
    }

    /**
     * 단답형 채점은 {@code QuizService.gradeShortAnswer}의 {@code trim + toLowerCase} 완전
     * 일치다. 정답이 "3-way handshake"면 학습자가 "3 way handshake"라고 써도 오답이다.
     * 프롬프트가 이 사실을 모르면 <b>채점 자체가 불가능한 답</b>이 나온다 —
     * 형식 규약({@code |} 구분)만 알려 주는 것으로는 부족하고 결과를 알려 줘야 한다.
     */
    @Test
    @DisplayName("단답형 채점이 완전 일치라는 사실을 프롬프트가 안다 — 모르면 채점 못 하는 답이 나온다")
    void explainsShortAnswerGradingRule() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[단답형 문제의 조건]")
                .as("채점 방식을 알려 줘야 채점 가능한 답을 낸다")
                .contains("앞뒤 공백과 대소문자만 정규화한 뒤의 완전 일치")
                .as("갈릴 수 있는 표기는 전부 적어야 한다")
                .contains("변형을 모두 | 로 적어야 한다")
                .as("한국어 서술 답은 완전 일치로 채점할 수 없다")
                .contains("한국어 문장으로 답하는 문제는 내지 마라");
    }

    /**
     * OX·단답형에는 품질 규칙이 아예 없었다. 객관식만 [오답 보기의 조건]을 통째로 갖고 있고
     * 나머지 둘은 {@code typeRule}의 형식 한 줄이 전부였다.
     */
    @Test
    @DisplayName("OX에도 품질 규칙이 있다 — '항상·절대'가 그대로 정답 단서가 되면 지문을 안 읽어도 찍힌다")
    void hasQualityRulesForOxType() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[OX 문제의 조건]")
                .contains("\"항상\", \"절대\", \"반드시\", \"모든\"")
                .as("참·거짓이 한쪽으로 몰리면 그것도 단서가 된다")
                .contains("참과 거짓을 고르게 섞는다");
    }

    /**
     * 해설 분량에 숫자를 박은 것을 지킨다. 문서 프롬프트에서 배운 것이 이 지점이다 —
     * 개수·분량을 숫자로 박은 지시만 실제로 지켜졌다. 승인된 17문제의 해설은 359~522자
     * (평균 441)였는데, 숫자가 없으면 그 품질이 유지된다는 보장이 없다.
     */
    @Test
    @DisplayName("해설에 분량 숫자가 박혀 있다 — 숫자 없는 품질 요구는 지켜지지 않는다")
    void pinsExplanationLength() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("프롬프트가 요구하는 분량과 검증기가 재는 분량은 같아야 한다")
                .contains("%d~%d자".formatted(
                        ProblemItemRule.EXPLANATION_MIN, ProblemItemRule.EXPLANATION_MAX))
                .as("상한을 준 대가로 되풀이 금지가 따라와야 한다")
                .contains("같은 말을 되풀이하지 마라")
                .as("틀렸을 때 어디로 돌아가면 되는지가 복습 동선이다")
                .contains("다시 읽을 절을 한 줄로 가리킨다");
    }

    @Test
    @DisplayName("해설은 규칙 → 구체적인 값으로 따라가는 예시 → 정답 확인 순서로 쓰라고 시킨다")
    void asksForWalkthroughExplanation() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("1. 규칙:", "2. 예시로 따라가기:", "3. 정답 확인:")
                .contains("\"무슨 일이 일어난다: 그때의 상태 → 결과\"")
                .contains("오답 하나하나가 왜 틀렸는지는 각 보기의 rationale에 적으므로");
    }

    /**
     * 승인된 해설 580개 중 571개가 "…따라가 보자" 줄로 시작했다. 프롬프트 예시에 그 줄이 있었기 때문이다.
     * 예시는 규칙보다 세게 따라 하므로, 금지 문구와 함께 예시에서도 그 줄이 빠져 있어야 한다.
     */
    @Test
    @DisplayName("해설은 규칙 한 문장, 소개 줄 없이 첫 걸음부터, 오답과 견주는 줄 없이 쓴다")
    void keepsExplanationLean() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("<한 문장>으로, 60자 안팎으로")
                .contains("장면을 소개하는 줄(\"…라고 하고 따라가 보자\")은 쓰지 않는다")
                .contains("견주는 한 줄도 쓰지 않는다")
                .as("예시가 금지한 줄을 그대로 보여 주면 모델은 예시를 따른다")
                .doesNotContain("라고 하고 따라가 보자.\n", "같은 장면에서 FIFO라면");
    }

    /**
     * "문제끼리 같은 개념을 다른 말로 물어보는 것" 금지는 무엇이 '다른 개념'인지 기준이 없어
     * 지킬 수가 없었다. {@code buildPrompt}의 중복 회피 목록은 <b>기존 문제</b>를 막을 뿐
     * 한 배치 안의 중복은 못 막는다. 근거 문서가 있으니 모델이 스스로 확인할 수 있는
     * 기준("서로 다른 절")으로 바꿨다.
     */
    /**
     * <b>절 개수가 요청 개수를 못 채운다.</b> 초급이 캘 절은 하나뿐이고 중급도 둘뿐인데
     * 배치는 5개를 요청한다. 예전 문구는 "한 절에서 두 문제를 뽑지 마라"에 초급 예외만
     * 달아 두어, 중급이 규칙을 지키려면 <b>다른 절로 넘어가는 수밖에</b> 없었다 —
     * 그게 바로 다음 날 재료를 먹어 치우는 경로다.
     *
     * <p>그래서 규칙을 "절을 나눠라"가 아니라 <b>"항목을 나눠라"</b>로 바꿨다.
     * 절이 모자라면 그 절을 더 잘게 쪼개는 것이 답이지, 옆 절로 가는 것이 답이 아니다.
     */
    @Test
    @DisplayName("절이 모자라면 옆 절이 아니라 그 절을 쪼개게 한다 — 중급도 캘 절이 둘뿐이다")
    void makesIntraBatchDuplicationCheckable() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[한 번에 만드는 문제들의 관계]")
                .as("'서로 다른 주제'는 판정 기준이 없다 — 문서의 항목으로 바꾼다")
                .contains("문서의 서로 다른 <항목>에서 나온다")
                .as("초급만 예외를 두면 중급이 갈 곳을 잃는다")
                .contains("초급이 캘 절은 하나뿐이고 중급도 둘뿐이라")
                .as("모자랄 때 어디로 갈지를 알려 줘야 옆 절로 새지 않는다")
                .contains("<그 절을 더 잘게 쪼개는> 것이 맞다");
    }

    /**
     * <b>실물 22문항 중 18개(82%)에서 정답이 가장 긴 보기였다.</b> 균등하면 25%다.
     * 지문을 읽지 않고 제일 긴 것만 골라도 맞는 상태였는데, 프롬프트에는 이미
     * "정답만 유독 길면 읽지 않고도 찍힌다"가 <b>있었다</b> — 숫자 없는 요구는 지켜지지 않는다.
     *
     * <p>검증기의 문턱과 같은 숫자여야 한다. 갈라지면 지시대로 쓴 문제가 매번 경고를 단다.
     */
    @Test
    @DisplayName("보기 길이 배수가 프롬프트와 검증기에 같은 숫자로 있다 — 82%가 정답 최장이었다")
    void pinsChoiceLengthRatio() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("%.1f배를 넘지 마라".formatted(ProblemItemRule.CHOICE_LENGTH_RATIO))
                .as("배수만 주면 정답이 최장인 상태는 그대로 남는다")
                .contains("<정답이 넷 중 가장 길면 안 된다>")
                .as("어느 쪽을 손볼지까지 정해 줘야 오답을 늘려 맞추지 않는다")
                .contains("정답에서 덜어내라")
                .as("자기 확인 목록에도 있어야 다 만든 뒤 대조한다")
                .contains("네 보기 중 정답이 가장 길면 고쳐라");
    }

    /**
     * 고급 오답이 자꾸 '오해'로 흐른 원인은 규칙끼리 싸운 것이었다.
     * [오답 보기의 조건]은 "흔히 저지르는 오해에 대응시켜라"라고 했고,
     * [난이도가 뜻하는 것]의 고급은 "조건이 달랐다면 옳았을 대응"이라고 했다.
     * 둘은 다른 것이다 — 오해는 틀린 믿음이고, 다른 상황의 정답은 틀리지 않았다.
     *
     * <p>2·3차 평가에서 고급 오답에 "격리 수준을 READ COMMITTED로 내린다"가 연속으로
     * 나왔다. 전형적인 오해형 오답이고, 어떤 조건에서도 정답이 되기 어렵다.
     */
    @Test
    @DisplayName("오답이 무엇을 담는지는 난이도가 정한다 — 고급 오답은 오해가 아니다")
    void splitsDistractorRuleByDifficulty() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("오답이 <무엇을 담는지는 난이도가 정한다>")
                .as("초·중급에는 오해형이 맞다 — 통째로 지우면 안 된다")
                .contains("초급·중급의 오답은 \"학습자가 흔히 저지르는 오해\"")
                .as("고급에만 예외를 명시해야 규칙이 안 싸운다")
                .contains("고급의 오답은 오해가 아니다")
                .as("모델이 스스로 판정할 기준을 줘야 지켜진다")
                .contains("\"이 대응이 정답이 되는 상황\"을 하나씩 떠올릴 수 있어야 한다");
    }

    /**
     * {@code [금지]}의 "지문에 정답 용어가 그대로 등장" 규칙이 <b>더 나은 초급 형태를 막고
     * 있었다</b>. 3차 평가에서 "MVCC에 대한 설명으로 옳은 것은?"이 나왔는데, 이건 앞선
     * 두 실행의 "…하는 기법의 이름은?"보다 낫다 — 용어를 지문에 두고 설명을 고르게 하면
     * 답이 새지 않는다. 규칙을 "답이 새는 경우"로 좁혔다.
     */
    @Test
    @DisplayName("설명 고르기 형태는 막지 않는다 — 금지 규칙이 더 나은 형태를 막고 있었다")
    void allowsPickTheDescriptionForm() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("정답 용어를 지문에 쓰고 그 정의를 빈칸으로 두는 식")
                .as("예외를 명시하지 않으면 모델이 안전한 쪽으로 피한다")
                .contains("<설명을 고르게> 하는")
                .as("왜 괜찮은지까지 있어야 판단이 선다")
                .contains("답이 용어가 아니라 설명이라");
    }

    /**
     * 지문·보기·해설은 {@code player.js}가 {@code escapeHtml}로 <b>평문</b>을 넣는다.
     * 백틱과 별표는 글자로 보인다. 반면 줄바꿈과 하이픈 목록은 CSS로 살렸으므로
     * (해설 22개 중 17개가 그 형태다) 함께 금지하면 해설이 오히려 나빠진다.
     */
    @Test
    @DisplayName("살릴 수 없는 마크다운만 막는다 — 목록까지 금지하면 해설이 나빠진다")
    void forbidsOnlyTheMarkdownThatCannotBeRendered() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("백틱(`)이나 별표(**)를 쓰는 것")
                .as("왜 안 되는지를 알려 줘야 지켜진다")
                .contains("화면에 평문 그대로 나가므로")
                .as("대신 무엇을 쓸지가 있어야 코드 인용을 아예 피하지 않는다")
                .contains("따옴표로 감싸라")
                .as("목록은 허용한다는 것을 명시해야 모델이 과잉 회피하지 않는다")
                .contains("줄바꿈과 하이픈 목록은 괜찮다");
    }

    /**
     * <b>2026-08-18 사용자 지적에서 나온 절이다.</b> 8/18 고급 5문제 중 셋의 보기에
     * {@code "SELECT ... FOR UPDATE"}·낙관적 잠금·갭 락이 들어 있었는데, 근거 문서 어디에도
     * 그 뜻이 없었다. 문서 쪽도 같은 날 고쳤지만 여기에도 한 겹이 필요하다 — 학습자는 보기를
     * 먼저 읽고, 문서로 돌아가는 것은 해설을 본 뒤다.
     *
     * <p><b>이 테스트가 진짜로 지키는 것은 예외 두 줄이다.</b> "정답인 용어에는 붙이지 마라"가
     * 빠지면 {@code [금지]}의 "지문이 답을 알려 주는 문제"와 정면으로 부딪히고, "문제를 쉽게
     * 만들라는 말이 아니다"가 빠지면 모델이 <b>난이도를 낮추는</b> 쪽으로 지시를 읽는다.
     * 규칙을 새로 넣을 때 기존 규칙과 부딪히는 자리를 같이 적지 않으면 모델은 둘 중 하나를
     * 버리는데, 어느 쪽을 버렸는지는 문제를 읽어야만 보인다.
     */
    @Test
    @DisplayName("문서에 없는 용어를 들여오지 않고, 어려운 용어는 괄호로 푼다 — 난이도는 그대로 둔 채")
    void requiresPlainLanguageForHardTerms() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("학습자가 뜻을 확인할 곳은 근거 문서뿐이다")
                .contains("문서에 없는 용어를 새로 들여오지 마라")
                .as("무엇을 하는지가 없으면 이름만 외우게 된다")
                .contains("괄호로 <무엇을 하는지> 한 줄 붙인다")
                .as("이게 빠지면 [금지]의 '지문이 답을 알려 주는 문제'와 부딪힌다")
                .contains("그 용어가 곧 정답인 문제에는 붙이지 마라")
                .as("이게 빠지면 모델이 난이도를 낮추는 쪽으로 읽는다")
                .contains("<용어의 문턱만> 낮춘다");
    }

    /* ── 난이도 재정의 ────────────────────────────────────────
     * 출발점은 "초급이 초급 같지 않다"였다. 실측해 보니 2026-08-16 초급 5문제 중 4개가
     * 상황 서술로 시작했고, 하나는 두 격리 수준을 나란히 놓고 비교시켰다(중급의 일).
     * 원인은 초급 규칙이 약해서가 아니라 <다른 규칙이 초급 규칙을 덮어썼기> 때문이다 —
     * 근거 문서 블록의 "문서가 설명한 원리를 다른 상황에 적용하게 만들어야 한다"가
     * 모든 난이도에 걸려 있었는데, 그 문장은 중급의 정의 그 자체다.
     * 아래 테스트들은 그 덮어쓰기가 되살아나는 것을 막는다. */

    @Test
    @DisplayName("세 난이도가 '무엇을 묻는가'로 갈린다 — '얼마나 어려운가'로는 중급과 고급이 구분되지 않았다")
    void definesDifficultyByWhatIsAsked() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[난이도가 뜻하는 것")
                .as("초급은 용어를 묻고 상황이 없다 — 이 한 줄이 초급 문제의 상한이다")
                .contains("<용어가 무엇인가>를 묻는다. 지문에 상황이 없다")
                // 2026-08-25에 "<원리를 처음 보는 상황에 적용>하게 한다"에서 넓혔다.
                // 그 문구가 중급을 상황 지문 하나로 묶어 두는 바람에 다른 형태가 나올 자리가 없었다.
                // 상황 적용은 이제 다섯 형태 중 하나이고, 형태 목록은 별도 테스트가 지킨다.
                .as("중급은 원리를 쓸 줄 아는지를 묻는다 — 형태는 그 아래에서 갈린다")
                .contains("<원리를 쓸 줄 아는가>를 묻는다")
                // 2026-08-25에 "<여러 대응 중 무엇을 고를지>를 묻는다"에서 넓혔다. 그 문구가
                // 고급을 상황 지문 하나로 묶어 두었는데, 정작 고급을 가르는 것은 지문 형태가
                // 아니라 <조건이 답을 가른다>는 오답 설계였다. 형태 목록은 별도 테스트가 지킨다.
                .as("고급은 조건이 답을 가르는 판단이다 — 형태는 그 아래에서 갈린다")
                .contains("<조건이 답을 가르는 판단>을 묻는다")
                .as("칸을 넘으면 다음 날 재료가 사라진다는 이유까지 줘야 지켜진다")
                .contains("다음 날 문제가 쓸 재료를 미리 먹어 치운다");
    }

    /**
     * <b>중급과 고급을 가르는 실제 기준.</b> 지문 형태로는 둘이 구분되지 않았다 —
     * 2026-08-13(중급)과 08-14(고급) 모두 "상황 서술 → 원인과 대응으로 가장 적절한 것은?"이었다.
     * 갈린 곳은 오답이었다. 중급 오답에는 명백히 틀린 것이 섞여 있었고("시각 동기화가 어긋났다"),
     * 고급 오답은 넷 다 다른 상황에서는 옳은 대응이었다(stampede 대응·샤딩·TTL 연장).
     *
     * <p>이건 모델이 <b>스스로 판정할 수 있는</b> 기준이라는 점이 중요하다. "더 어렵게 내라"는
     * 지킬 수도 확인할 수도 없지만, "명백히 틀린 보기가 있는가"는 세어 볼 수 있다.
     */
    @Test
    @DisplayName("중급·고급은 오답 설계로 갈린다 — 지문 형태로는 둘이 똑같았다(08-13과 08-14 실측)")
    void separatesIntermediateFromAdvancedByDistractorDesign() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                // "어느 형태든"은 2026-08-25에 붙었다. 중급에 다섯 형태가 열리면서 오답 성격이
                // 형태마다 갈릴 위험이 생겼는데, 그게 풀리면 판정형이 그대로 고급이 된다.
                .as("중급 오답은 원리를 이해했으면 틀렸음을 아는 것 — 형태가 늘어도 이건 그대로다")
                .contains("오답은 어느 형태든 원리를 잘못 적용한 판단이다")
                .as("고급 오답은 조건이 달랐다면 옳았을 대응 — 넷 다 그럴듯해야 한다")
                .contains("오답은 조건이 달랐다면 옳았을 대응이다")
                .as("판정 기준이 있어야 모델이 스스로 고칠 수 있다")
                .contains("중급인데 네 보기가 전부 그럴듯하면 그건 고급이다")
                .contains("고급인데 명백히 틀린 보기가 하나라도 있으면 그 문제는 고급이 아니다");
    }

    /**
     * 초급 지문 길이를 <b>프롬프트에도 숫자로</b> 적었는지 — 검증기만 숫자를 알면 반쪽이다.
     *
     * <p>이 저장소에서 숫자로 박은 지시만 실제로 지켜졌다(해설 분량, 문서 절 개수).
     * "한두 문장"은 모델도 사람도 서로 다르게 읽는다. 그리고 두 숫자가 갈라지면
     * <b>지시대로 쓴 지문이 매번 경고를 달고 나온다</b> — 해설 분량에 건 것과 같은 자물쇠다.
     */
    /**
     * <b>반쪽짜리 규칙이 만든 사고.</b> [해설] 절은 "나머지 보기가 왜 틀렸는지 짚어라"라고
     * 시키면서 <b>가리키는 방법</b>은 안 알려 줬다. 모델은 지시를 지키려고 순서로 가리켰고,
     * 2026-08-17 평가 실행에서 중급 3문제가 <b>전부</b> "두 번째 보기는"으로 나왔다.
     *
     * <p>내보낼 때 보기를 섞으므로(커밋 9a4fd6b) 그대로 두면 학습자만 틀린 해설을 읽는다.
     * 검수자는 섞이기 전 화면을 보기 때문에 사람 눈으로는 영영 안 걸린다 —
     * 검증기가 세지 않았으면 9개 중 3개가 그대로 나갔다.
     *
     * <p>금지만 적지 않고 <b>대신 무엇을 하라</b>까지 예시로 붙인 이유: 이 저장소에서
     * 예시가 규칙을 이긴다는 것을 이미 확인했다. "쓰지 마라"만 있으면 모델은 보기를
     * 아예 안 짚는 쪽으로 도망갈 수 있는데, 그건 설명의 값어치를 깎는다.
     *
     * <p><b>2026-08-27</b>: 설명이 보기 행으로 옮겨 가면서 요구가 "내용으로 인용하라"에서
     * <b>"다른 보기를 아예 가리키지 마라"</b>로 바뀌었다. 자기 자리에 붙어 있으므로 가리킬
     * 대상이 없는 것이 정상이다. 나쁜 예에 번호 형태를 <b>둘</b> 넣은 것은 실물이 둘 다로
     * 나왔기 때문이다 — "②번"과 "두 번째 보기는".
     */
    @Test
    @DisplayName("다른 보기를 가리키지 말라고 시킨다 — 섞으면 학습자만 어긋난 설명을 읽는다")
    void tellsModelNotToPointAtOtherChoices() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("무엇을 하라는지가 있어야 설명을 아예 안 쓰는 쪽으로 도망가지 않는다")
                .contains("<다른 보기를 가리키지 마라.>")
                .as("왜 그런지를 줘야 지켜진다 — 이 프롬프트의 오랜 방식")
                .contains("보기 순서를 섞으므로")
                .as("예시가 규칙을 이긴다 — 실물로 나온 두 형태를 모두 나쁜 예로 준다")
                .contains("(X) ②번과 달리")
                .contains("(X) 두 번째 보기는")
                .as("그 보기 하나만 읽어도 통해야 한다 — 화면에서 떨어져 나온다")
                .contains("그 보기 하나만 놓고 읽어도 뜻이 통해야 한다");
    }

    @Test
    @DisplayName("초급 지문 길이가 프롬프트와 검증기에 같은 숫자로 있다 — 한쪽만 알면 반쪽이다")
    void pinsBeginnerQuestionLength() {
        assertThat(prompt(Difficulty.BEGINNER, DOC))
                .contains("%d자 이내".formatted(ProblemItemRule.BEGINNER_QUESTION_MAX));
        // 2026-09-17: 중급도 초급처럼 "이내"로 돌아왔다. 상황형이 빠지면서 지문에 하한을 걸
        // 이유가 사라졌다 — 비교·인과·판정·순서는 짧은 것이 정상이고, 하한을 걸면 짧아도 되는
        // 문제에 군더더기를 붙이게 된다(SITUATION_QUESTION_MIN 주석과 같은 판단).
        assertThat(prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC))
                .as("중급 상한도 검증기 상수와 같은 숫자여야 한다 — 갈라지면 잘 쓴 지문이 매번 경고를 단다")
                .contains("%d자 이내".formatted(ProblemItemRule.INTERMEDIATE_QUESTION_MAX));
    }

    @Test
    @DisplayName("초급이 중급으로 넘어가는 두 경로를 이름 붙여 막는다 — 실제로 그 둘로 넘어갔다")
    void blocksTheTwoWaysBeginnerDriftsUpward() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("08-16 초급 5문제 중 4개가 배경 서술로 시작했다")
                .contains("초급인데 \"~하고 있다\", \"~했다\"로 배경을 서술했다면")
                .as("READ COMMITTED와 REPEATABLE READ를 나란히 놓고 비교시킨 문제가 초급으로 나왔다")
                .contains("초급인데 두 개념을 나란히 놓고");
    }

    /**
     * 초급이 어려워진 <b>직접 원인</b>을 막는다. 근거 문서 블록에 "문서가 설명한 원리를
     * 다른 상황에 적용하게 만들어야 이해를 확인할 수 있다"가 난이도와 무관하게 실려 있었다.
     * 그 문장은 중급의 정의라, 초급 규칙과 부딪히면 이쪽이 이겼다.
     */
    @Test
    @DisplayName("근거 문서 블록이 모든 난이도에 '새 상황에 적용하라'를 걸지 않는다 — 이게 초급을 밀어 올렸다")
    void doesNotForceApplicationOnEveryDifficulty() {
        assertThat(prompt(Difficulty.BEGINNER, DOC))
                .as("초급에까지 걸리면 상황을 지어내게 된다 — 실제로 그렇게 났다")
                .doesNotContain("다른 상황에 적용하게 만들어야")
                .as("적용 여부는 난이도가 정한다는 것을 그 자리에서 알려 줘야 한다")
                .contains("초급에는 상황을 붙이지 마라");
    }

    /**
     * 예시를 지문 한 줄에서 <b>보기까지 갖춘 통 문항</b>으로 바꾼 것을 지킨다.
     *
     * <p>난이도를 실제로 가르는 것은 오답인데, 지문 한 줄짜리 예시로는 오답 설계가
     * 전달되지 않는다. 그리고 이 저장소는 <b>예시가 규칙을 이긴다</b>는 것을 이미 확인했다 —
     * 문서 프롬프트의 "핵심 용어를 하이픈 목록으로" 규칙이 바로 아래 예시에 하이픈이
     * 없다는 이유로 무시됐다. 그렇다면 예시 쪽에 투자하는 것이 맞다.
     */
    @Test
    @DisplayName("난이도 예시가 보기와 판정 근거까지 갖췄다 — 지문 한 줄로는 오답 설계가 전달되지 않는다")
    void difficultyExamplesShowDistractorsNotJustQuestions() {
        String beginner = prompt(Difficulty.BEGINNER, null);
        String intermediate = prompt(Difficulty.INTERMEDIATE, null);
        String advanced = prompt(Difficulty.ADVANCED, null);

        assertThat(List.of(beginner, intermediate, advanced)).allSatisfy(p ->
                assertThat(p).as("보기 없이 지문만 보여 주면 난이도의 핵심(오답 설계)이 빠진다")
                        .contains("보기:")
                        .as("예시 주제를 그대로 베껴 가면 매일 TCP 문제만 나온다")
                        .contains("주제(TCP)는 가져다 쓰지 마라"));

        // 왜 그 난이도인지를 예시에 붙여야 모델이 자기 결과와 대조할 수 있다.
        assertThat(beginner).contains("왜 초급인가");
        assertThat(intermediate).contains("왜 중급인가");
        assertThat(advanced).contains("왜 고급인가");

        // 한 요청에는 그 난이도의 예시만 실린다 — 나머지 둘이 보이면 넘어갈 빌미가 된다.
        assertThat(beginner).as("초급 요청에 고급 예시가 함께 실리면 안 된다")
                .doesNotContain("왜 고급인가");
    }

    /**
     * <b>{@code [용어]} 절의 예외가 예시로도 보이는지.</b> 그 절은 "어려운 용어는 괄호로 뜻을
     * 붙여라"와 "단, 정답인 용어에는 붙이지 마라"를 함께 요구한다. 뒤쪽은 {@code [금지]}의
     * "지문이 답을 알려 주는 문제"와 부딪히지 않으려고 둔 예외인데, 규칙 둘이 서로를 자르면
     * 모델은 <b>둘 중 하나를 버린다</b>. 어느 쪽을 버렸는지는 문제를 읽어야만 보인다.
     *
     * <p>마침 초급 예시가 그 예외에 딱 맞는 사례라(정답이 TIME_WAIT라는 용어 자체다) 두 줄로
     * 실물을 보여 준다. 서술을 늘리는 것보다 확실하다는 판단은 이 클래스가 이미 여러 번 확인했다.
     */
    @Test
    @DisplayName("초급 예시가 '정답인 용어에는 뜻을 달지 않는다'를 실물로 보여 준다 — 규칙 둘이 부딪히는 자리다")
    void beginnerExampleDemonstratesTheTerminologyException() {
        assertThat(prompt(Difficulty.BEGINNER, null))
                .contains("용어 처리:")
                .as("정답이 용어 자체인 문제에 뜻을 달면 지문이 답을 알려 준다")
                .contains("정답이 TIME_WAIT 자체이므로 지문·보기에 뜻을 괄호로 달지 않았다");
    }

    /**
     * 초급 예시가 {@code [오답 보기의 조건]}의 "질문이 뜻을 풀었으면 보기는 용어만"을 스스로 지키는지.
     *
     * <p>2026-09-25에 그 규칙을 넣었는데도 초급 배치에서 같은 결함이 이어졌다(09-28 2건,
     * 09-30 1건, 10-02 2건). 예시의 정답 보기가 {@code TIME_WAIT — 먼저 닫은 쪽이…}로 지문을
     * 되받고 있었고, 모델은 규칙이 아니라 예시를 따랐다.
     */
    @Test
    @DisplayName("초급 예시의 보기는 용어만 적는다 — 뜻을 붙이면 정답만 지문을 되받는 꼴을 예시가 가르친다")
    void beginnerExampleChoicesAreTermsOnly() {
        String beginner = prompt(Difficulty.BEGINNER, null);
        String choices = beginner.substring(beginner.indexOf("보기: (정답)"), beginner.indexOf("왜 초급인가"));

        assertThat(choices)
                .as("보기에 뜻이 붙으면 정답의 뜻만 지문과 닮는다")
                .doesNotContain("—")
                .contains("TIME_WAIT", "CLOSE_WAIT", "SYN_RECEIVED", "LAST_ACK");
        assertThat(beginner)
                .as("왜 용어만 적었는지를 예시 옆에 적어야 모델이 자기 결과와 대조한다")
                .contains("보기 처리:");
    }

    /* ── 업로드 문서 분기 (2026-08-18) ──────────────────────────
     * 관리자가 아무 문서나 올려 문제를 뽑는 경로가 생겼다. 프롬프트의 "이번 난이도는 이 절을
     * 캐라" 지시는 '## 무엇인가'처럼 <우리 문서 양식의 절 이름>을 직접 지목하는데, 사내 위키나
     * 블로그 글에는 그런 절이 없다. 없는 절을 지목하면 모델은 오류를 내지 않고 조용히 아무 데나
     * 캔다 — 8/15에 겪은 사고(없는 이름을 지목하던 지시)와 정확히 같은 실패다. */

    /**
     * <b>이 테스트의 진짜 목적은 배치를 지키는 것이다.</b> 업로드 분기를 넣으면서 기존 경로의
     * 절 지목이 사라지면 배치 문제의 품질이 조용히 떨어진다 — 문제는 정상적으로 생성되고
     * 검증도 통과하며, 사흘 뒤 난이도가 뒤섞인 것을 사람이 알아차려야 한다.
     */
    @Test
    @DisplayName("생성 문서는 여전히 절 이름을 지목한다 — 업로드 분기가 배치 경로를 건드리면 안 된다")
    void generatedDocumentStillNamesSections() {
        assertThat(prompt(Difficulty.ADVANCED, DOC))
                .contains("## 언제 깨지는가")
                .doesNotContain("이 문서는 우리 양식이 아니다");
    }

    /**
     * 업로드 문서에는 절 이름이 나가면 안 된다. 나가면 모델이 없는 절을 찾다가
     * 아무 데나 캐는데, 그게 이 분기를 만든 이유 그대로다.
     *
     * <p>마지막 단언이 이 분기의 알맹이다 — 임의의 문서에는 그 난이도의 재료가 아예 없을 수
     * 있는데, 지시가 없으면 모델은 개수를 맞추려고 지어낸다. 재료가 마를 가능성이 배치보다
     * 훨씬 높은 경로라 시스템 프롬프트의 [개수를 채우지 못할 때]에 더해 여기서 한 번 더 적는다.
     */
    @Test
    @DisplayName("업로드 문서에는 절 이름 대신 역할로 지시한다 — 없는 절을 찾으면 아무 데나 캔다")
    void uploadedDocumentDescribesRolesInsteadOfSectionNames() {
        SourceDocument uploaded = new SourceDocument(
                "uploaded", "사내 카프카 운영 가이드", "# 사내 카프카 운영 가이드\n\n본문이다.",
                SourceDocument.Kind.UPLOADED);

        for (Difficulty difficulty : Difficulty.values()) {
            assertThat(prompt(difficulty, uploaded))
                    .as("%s: 우리 양식의 절 이름이 업로드 문서에 나가면 안 된다", difficulty)
                    .doesNotContain("## 무엇인가")
                    .doesNotContain("## 언제 깨지는가")
                    .doesNotContain("## 실무에서는 이렇게 쓴다")
                    .as("%s: 절 이름을 못 쓰니 무엇을 찾을지 역할로 말해야 한다", difficulty)
                    .contains("정해진 절 이름을 찾지 마라")
                    .as("%s: 재료가 없으면 지어내지 말고 적게 내라는 것이 이 분기의 알맹이다", difficulty)
                    .contains("억지로 만들지 말고 만들 수 있는 만큼만 내라");
        }
    }

    /**
     * 양식 분기는 <b>절 지목 한 곳</b>이다. 난이도 정의·오답 조건·해설 규칙·용어 규칙은 문서
     * 양식과 무관하므로 업로드에도 똑같이 실려야 한다. 이게 깨지면 프롬프트가 사실상 둘로
     * 갈라진 것이고, 다음에 한쪽만 고쳐서 어긋난다.
     */
    @Test
    @DisplayName("양식과 무관한 규칙은 업로드에도 그대로 실린다 — 갈라진 건 절 지목 한 곳뿐이다")
    void uploadedPathKeepsAllFormatAgnosticRules() {
        SourceDocument uploaded = new SourceDocument(
                "uploaded", "사내 문서", "# 사내 문서\n\n본문", SourceDocument.Kind.UPLOADED);

        assertThat(prompt(Difficulty.ADVANCED, uploaded))
                .as("근거 문서 안에서만 내라는 지시는 출처와 무관하다")
                .contains("이 문서에 실제로 담긴 내용으로만 문제를 만들어라")
                .as("난이도 예시는 문서 양식과 상관없다")
                .contains("왜 고급인가");
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("시스템 프롬프트는 두 경로가 공유한다 — 복제하면 언젠가 어긋난다")
                .contains("[용어]")
                .contains("[오답 보기의 조건]");
    }

    /**
     * <b>사용자가 실물을 짚어 만든 규칙이라 문구가 사라지면 곧바로 되돌아간다.</b>
     * 문제가 된 지문은 "여러 쓰레드가 같은 메서드를 동시에 실행하는 코드를 점검했다…"였다.
     * 누가 왜 점검하는지가 없고, 같은 일을 하는 지역 카운터와 static 카운터를 둘 다 두는
     * 코드는 현실에 없다 — 두 메모리 영역을 대조하려고 발명한 장치였다.
     *
     * <p>원인은 중급 규칙이 "상황에 적용하게 하라"고만 말할 뿐 <b>있을 법한 상황이어야 한다는
     * 요구가 없었던</b> 것이다. 모델에게는 개념이 드러나는 최소 장치를 짜는 쪽이 실무 장면을
     * 지어내는 것보다 안전하므로, 규칙이 비면 언제나 그쪽으로 간다.
     *
     * <p>여기서 지키는 것은 넷이다: 상황의 성격(기능·장애), 지문에 있어야 할 두 요소,
     * 실험 상황 금지, 그리고 <b>실물 (X)/(O) 대비</b>. 마지막이 특히 중요하다 —
     * 이 저장소에서 추상적 금지는 여러 번 무시됐고 실물 예시는 지켜졌다.
     */
    @Test
    @DisplayName("상황 지문은 있을 법한 기능·장애여야 한다 — 개념을 보여주려는 장치는 사람이 못 읽는다")
    void requiresRealisticScenariosForSituationalDifficulties() {
        // 시스템 프롬프트에 둔다 — 난이도마다 바뀌는 값이 아니고, 두 경로(배치·업로드)가
        // 함께 쓰는 규칙이다. 난이도별 예시(user 메시지)와 헷갈리지 않게 대상을 못 박는다.
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("상황의 성격을 못 박지 않으면 실험 장치가 나온다")
                .contains("실제로 있을 법한 기능이나 장애")
                .contains("개념을 보여주려고 장치를 지어내지 마라")
                .as("기대값이 없어서 못 읽혔다 — 목적과 증상을 둘 다 요구한다")
                .contains("무엇을 하려던 중인가")
                .contains("무엇이 어긋났는가")
                .as("실험 상황은 이 표현들로 시작한다")
                .contains("~를 점검했다")
                // 2026-09-17: 상황 지문은 고급 전용이 됐다. 하한만 남는다 — 상한은 고급 지문에
                // 걸어 둔 적이 없고(조건을 적다 보면 길어지는 것이 정상), 짧은 쪽이 결함이다.
                .as("하한을 박는다 — 없던 동안 실측 다섯이 118~173자로 상한 근처에도 안 갔다")
                .contains("고급 상황 지문은 %d자 이상으로 쓴다"
                        .formatted(ProblemItemRule.SITUATION_QUESTION_MIN))
                .as("줄 이름은 화면과 검사기가 함께 쓰는 약속이다 — 하나라도 빠지면 칸이 안 나뉜다")
                .contains("  상황: ", "  조건: ", "  증상: ", "  확인한 것: ", "  용어: 이름 = 뜻")
                .contains("%d자를 넘기지 않는다".formatted(ProblemItemRule.ADVANCED_QUESTION_MAX))
                .as("추상적 금지보다 실물 대비가 훨씬 잘 지켜진다")
                .contains("두 메모리 영역을 대조하려고 발명한 장치다")
                .as("자기 점검 항목이 있어야 모델이 만든 뒤 스스로 걸러낸다")
                .contains("실제 서비스에 왜 있는지");
    }

    /**
     * <b>2026-08-25 신설 — 중급이 묻는 다섯 형태.</b>
     *
     * <p>중급이 오래 상황 적용형 하나로만 나왔다. 원인은 프롬프트 안의 <b>자기모순</b>이었다 —
     * {@code [난이도가 뜻하는 것]}은 중급을 "지문에 상황이 한 문단"으로 못 박았는데,
     * {@code [난이도를 스스로 확인하는 법]}에는 "두 개념을 나란히 놓고 물었다면 중급이다"가 있었다.
     * 비교형이 이미 중급으로 분류돼 있으면서 정의에는 없었던 것이다. 모델은 앞쪽 정의를 따랐다.
     *
     * <p>여기서 지키는 것은 셋이다: 다섯 형태가 <b>이름과 함께</b> 있는가(questionKind에 적을 값이라
     * 이름이 정확해야 한다), 경계선이 있는가, 배분 바닥이 숫자로 박혔는가.
     *
     * <p><b>경계선 단언이 가장 중요하다.</b> 형태를 열면 초급·고급으로 새기 쉬운데, 그 사정을
     * 함께 적지 않으면 모델이 규칙 둘 중 하나를 조용히 버린다 — {@code [용어]} 절과
     * {@code [제목]} 절에서 이미 두 번 배운 것이다.
     */
    @Test
    @DisplayName("중급은 네 형태로 낸다 — 경계선을 함께 적지 않으면 초급·고급으로 샌다")
    void opensFiveQuestionKindsForIntermediateWithBoundaries() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[중급이 묻는 네 형태]")
                .as("questionKind에 적을 값이라 이름이 스키마와 정확히 같아야 한다")
                .contains("COMPARISON").contains("CAUSE")
                .contains("JUDGMENT").contains("SEQUENCE")
                .as("중급의 정의 자체가 바뀌었다 — 초급 바로 위 한 칸이다")
                .contains("중급은 <원리를 쓸 줄 아는가>를 묻는다")
                .contains("초급 바로 위 <한 칸>이다")
                // 2026-09-17: 사용자가 중급에서 상황형을 뺐다. 장면을 읽어 내는 과제가 얹히면
                // 중급이 초급 바로 위 한 칸이 되지 못한다. 금지를 문장으로 적어 두지 않으면
                // 모델은 기억하는 형식(상황형)으로 돌아간다.
                .as("상황형은 중급에서 아예 닫혔다 — 개수 상한이 아니라 형태 목록이 막는다")
                .contains("SITUATION(상황 적용)은 <중급에 쓰지 마라>")
                .contains("지문에 실무 장면을 넣지 마라")
                .as("판정형은 초급으로, 비교형은 고급으로 새기 쉽다 — 경계를 실물로 대비시킨다")
                .contains("[중급이 초급·고급으로 새지 않게 하는 법]")
                .contains("진술이 <정의>면 초급이고")
                .contains("고급은 <주어진 상황에서의 선택>을 묻는다")
                .as("형태가 늘어도 중급의 오답 성격은 그대로다 — 이게 풀리면 전부 고급이 된다")
                .contains("넷이 전부 그럴듯하면 그건 고급이다")
                .as("길이 하한을 걸면 짧아도 되는 문제에 군더더기를 붙인다")
                .contains("네 형태 모두 지문 길이 하한이 없다");
    }

    /**
     * <b>고급에도 형태 배분 상한이 있는지</b>(2026-09-14 신설).
     *
     * <p>중급에는 08-25부터 "SITUATION 최대 2개"가 있었는데 <b>고급에는 상한이 없었다</b>.
     * 결과는 위 중급 사고와 똑같았다 — 09-14 실물 두 문항이 둘 다 상황형이었고,
     * 09-10·09-13을 되짚어 봐도 같은 쏠림이다.
     *
     * <p><b>왜 고급에서 더 잘 무너지는가.</b> 세 형태 중 a(SITUATION)에만 재료가 적혀 있다 —
     * "## 언제 깨지는가 절의 실패 사례가 주 재료다". b·c에는 예시 문장만 있어서, 모델이 보기에
     * <b>재료가 있는 형태는 하나뿐</b>이다. 그래서 상한만 걸면 부족하고 "b·c도 같은 절에서
     * 캔다"를 함께 적어야 한다. 규칙과 함께 규칙이 지켜질 방법을 주는 것이 이 프롬프트의 원칙이다.
     *
     * <p>쏠리면 손해가 분명하다. 상황형은 지문이 150자를 넘으므로, 셋 다 상황형이면
     * <b>지문만 길어지고 묻는 것은 하나</b>가 된다.
     */
    @Test
    @DisplayName("고급도 형태를 섞는다 — 상한만 걸고 재료를 안 알려 주면 상황형으로 쏠린다")
    void capsSituationShareForAdvanced() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("상한이 없으면 셋 다 상황형으로 내도 아무도 말리지 않는다")
                .contains("[고급도 형태를 섞어라] — SITUATION은 최대 1개")
                .as("숫자로 배분을 박지 않으면 상한을 목표로 읽는다 — 중급에서 겪은 것")
                .contains("SITUATION 1개 + b·c에서 2개")
                .as("b·c에 재료가 없다고 읽히면 상한을 걸어도 a로 돌아온다")
                .contains("b와 c도 같은 절에서 캔다")
                .as("쏠릴 때의 손해를 적어 둬야 규칙이 지켜진다")
                .contains("지문만 길어지고 묻는 것은 하나가 된다");
    }

    /**
     * <b>2026-08-25 신설, 2026-08-27 개정 — 오답을 짚는 자리가 해설에서 보기로 옮겼다.</b>
     *
     * <p>보기 번호 지칭은 여전히 <b>차단</b>이다. 보기를 섞어 내보내기로 한 이상 번호로 가리킨
     * 문장은 반드시 틀리는데, 검수자는 섞이기 전 화면을 보므로 번호가 맞아 보인다 —
     * 사람 눈으로는 영영 안 걸리는 결함이라 기계가 막는다. 프롬프트에도 <b>버려진다는 사실</b>을
     * 적어야 한다. "권고인 줄 알았다"는 상태로 두면 요금을 내고 만든 문제가 통째로 버려진다.
     *
     * <p>달라진 것은 <b>어디에 적는가</b>다. 오답 설명이 {@code Choice.rationale}로 옮겨 가면서
     * "큰따옴표로 인용하라"는 요구가 사라졌다 — 설명이 그 보기에 붙어 있으니 가리킬 필요가 없다.
     * 대신 <b>다른 보기를 가리키지 마라</b>가 새로 필요해졌다. 옮겨 놓고도 "③번과 달리"를 쓰면
     * 옮기기 전과 똑같이 어긋나고, 짝이 맞아 보여서 더 안 걸린다.
     *
     * <p>형태별로 가른 것은 그대로 지킨다. 무엇이 틀렸는지가 형태마다 다른데 상황형 기준으로만
     * 적혀 있으면, 판정형 설명이 "이 상황에서는"으로 시작하는 헛소리가 된다.
     */
    @Test
    @DisplayName("오답 설명은 보기마다 붙이고 형태별로 다르게 짚는다 — 번호 지칭은 버려진다고 적는다")
    void requiresPerChoiceRationalesAndKindAwareExplanations() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("하나라도 비면 학습자 화면에 빈 칸이 생긴다")
                .contains("오답이 셋이면 셋을 다 채운다")
                .as("검사가 재는 최소 길이와 프롬프트가 요구하는 길이는 같아야 한다")
                .contains("%d자 이상".formatted(ProblemItemRule.RATIONALE_MIN))
                .as("정답 쪽에 적으면 저장할 때 버려진다 — 비우라고 적어야 한다")
                .contains("정답 보기는 빈 문자열로 둔다")
                .as("차단이라는 사실을 적지 않으면 권고로 읽고 어긴다")
                .contains("저장 단계에서 통째로 버려진다")
                .as("형태마다 무엇이 틀렸는지가 다르다 — 상황형 기준으로만 적으면 나머지가 헛돈다")
                .contains("짚는 방식은 <형태에 따라 다르다>")
                .contains("그 진술의 어느 부분이 사실과 다른지")
                .contains("그 순서로 하면 무슨 일이 나는지");
    }

    /**
     * <b>2026-08-27 신설 — 해설과 오답 설명이 같은 말을 두 번 하지 않게.</b>
     *
     * <p>오답 설명을 보기로 옮기면서 해설에는 "왜 정답인가"만 남겼다. 그런데 모델에게는
     * 해설에 오답까지 쓰던 <b>옛 습관</b>이 있고, 스키마가 두 자리를 다 주므로 양쪽에 쓰는 것이
     * 가장 안전한 선택으로 보인다. 그러면 화면에 같은 문장이 두 번 나온다.
     * 이 저장소가 여러 번 확인한 대로 <b>금지는 명시해야 지켜진다</b>.
     */
    @Test
    @DisplayName("해설은 정답 근거만 맡는다고 못 박는다 — 안 적으면 양쪽에 다 쓴다")
    void keepsExplanationFromRepeatingWrongChoiceReasons() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("무엇만 쓰는 자리인지가 있어야 범위가 좁혀진다")
                .contains("<왜 정답인지>의 근거만 쓴다")
                .as("어디에 적는지를 알려 줘야 옮겨 쓴다 — 금지만 하면 아예 안 쓴다")
                .contains("각 보기의 rationale에");
    }

    /**
     * <b>2026-08-21 신설 — 문제 목록 화면이 보여 줄 이름.</b> {@code problem} 테이블에는 지문뿐이라
     * 앞부분을 잘라 쓰는 수밖에 없었는데, 사흘 전 [상황 지문 쓰는 법]으로 중급·고급 지문을
     * 실무 장면으로 바꾼 참이라 첫 문장이 이제 <b>상황 서술</b>이다. 한 개선이 다른 곳의 전제를
     * 무너뜨린 자리라, 그 사정을 프롬프트에도 적어 두어야 모델이 지문을 옮겨 오지 않는다.
     *
     * <p><b>여기서 가장 중요한 단언은 "정답을 제목에 쓰지 마라"다.</b> 제목은 <b>안 푼 문제의
     * 목록에도</b> 뜬다. 이 줄이 빠지면 목록만 훑어도 답이 보이는 문제가 나오는데, 그건
     * {@code [금지]}의 "지문이 답을 알려 주는 문제"가 화면 하나 건너에서 되살아나는 것이다.
     * {@code [용어]} 절에서 배운 것 그대로 — 새 규칙은 <b>기존 규칙과 부딪히는 자리</b>를
     * 함께 적지 않으면 모델이 둘 중 하나를 조용히 버린다.
     */
    @Test
    @DisplayName("제목은 물음이 아니라 이름이고, 정답을 담지 않는다 — 목록만 읽고 답이 보이면 문제가 죽는다")
    void requiresANameNotAQuestionForTheListTitle() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[제목]")
                .as("명사구라고 못 박지 않으면 지문의 물음을 그대로 옮겨 온다")
                .contains("<명사구>로 적는다")
                .contains("물음이 아니라 이름이다")
                .as("프롬프트가 요구하는 길이와 검증기가 재는 길이는 같아야 한다")
                .contains("%d자 이내".formatted(ProblemItemRule.TITLE_MAX))
                .as("중급·고급 지문의 첫 문장은 이제 상황 서술이라 옮겨 오면 제목이 안 된다")
                .contains("지문의 첫 문장을 옮겨 오지 마라")
                .as("제목은 안 푼 문제의 목록에도 뜬다 — 이게 빠지면 [금지]의 규칙이 화면 건너에서 무너진다")
                .contains("정답을 제목에 쓰지 마라")
                .as("추상적 금지보다 실물 대비가 잘 지켜진다는 것을 이 프롬프트는 여러 번 확인했다")
                .contains("(X) 이 상황의 원인으로 가장 적절한 것은?")
                .contains("(O) static 필드에 여러 쓰레드가 동시에 쓸 때의 값 유실");
    }

    /**
     * <b>2026-08-25 신설 — 고급도 형태가 셋이다.</b>
     *
     * <p>전에는 고급이 "지문에 상황과 이미 시도한 것이 있다"로 못 박혀 사실상 상황형 하나였다.
     * 그런데 고급이 캐는 절을 열어 보니 재료가 더 넓었다 — {@code ### 흔한 오해}와
     * {@code ## 면접에서 이렇게 물어본다}의 질문들은 상황 지문으로 만들려면 <b>장면을 지어내야</b>
     * 한다. 이 프롬프트가 가장 경계하는 실패 방식이 그것이다.
     *
     * <p>여기서 지키는 것은 셋이다: 세 형태가 열렸는가, 둘이 <b>이유와 함께</b> 닫혔는가,
     * 그리고 <b>조건 명세</b>가 필수로 남았는가.
     *
     * <p>마지막이 가장 중요하다. 상황 서사를 선택으로 돌리면 "조건이 달랐다면 옳았을 오답"을
     * 만들 근거가 사라질 수 있다 — 조건이 없으면 그냥 중급이다. 서사를 빼는 대신 조건을
     * 못 박지 않으면 고급이 통째로 중급으로 내려앉는다.
     */
    @Test
    @DisplayName("고급은 셋만 쓰고 조건 명세가 필수다 — 조건이 빠지면 고급이 중급으로 내려앉는다")
    void opensThreeKindsForAdvancedAndRequiresExplicitConditions() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[고급이 묻는 세 형태]")
                .as("고급의 정의 자체가 바뀌었다 — 상황은 조건을 적는 한 가지 방법일 뿐이다")
                .contains("고급은 <조건이 답을 가르는 판단>을 묻는다")
                .as("닫은 둘은 이유와 함께 적어야 한다 — 이유 없는 금지는 이 프롬프트에서 무시됐다")
                .contains("JUDGMENT(진술 판정)와 SEQUENCE(순서·절차)는 고급에 쓰지 마라")
                .contains("중급 판정형과 겉모습이 같아")
                .contains("\"넷 다 그럴듯\"이 성립하지 않는다")
                .as("서사를 선택으로 돌린 대신 조건을 못 박지 않으면 고급이 사라진다")
                .contains("[고급에는 조건이 반드시 있어야 한다]")
                .contains("없으면 그냥 중급이다")
                .as("조건을 적는 두 방법을 실물로 대비시킨다")
                .contains("(X) Write-Back과 Write-Through 중 무엇이 더 나은가?")
                .contains("조건이 달랐다면 다른 보기가 정답이 된다");
    }

    /**
     * <b>2026-08-25 신설 — 형태를 갈라도 문형이 같으면 소용없다.</b>
     *
     * <p>실측이 이 규칙을 부른 자리다. SYSTEM_DESIGN 중급 6문제 중 다섯이 "~가장 적절한 것은?"으로
     * 끝났고, 지문 첫머리는 {@code [업종] 앱의 ○○ 상세}가 넷이었다. 업종만 갈아 끼운 같은 문제다.
     * 반면 NETWORK 5문제는 <b>전부 상황형인데도</b> 첫머리와 물음이 다섯 가지로 달랐다 —
     * 그러니 문제는 형태가 아니라 <b>문형</b>이다.
     *
     * <p>실물 (X)/(O) 대비를 지키는 것이 특히 중요하다. 마지막 물음은 기계가 세지만
     * ({@code ProblemItemRule.batchWarningsOf}) <b>첫 문장 틀은 셀 수가 없다</b> — 업종이 매번
     * 달라 문자열로는 안 겹치기 때문이다. 그쪽은 예시에 기댈 수밖에 없고, 이 저장소에서
     * 추상적 금지는 여러 번 무시됐지만 실물 예시는 지켜졌다.
     */
    @Test
    @DisplayName("한 배치에서 문형을 반복하지 말라고 실물로 대비시킨다 — 첫 문장 틀은 기계가 셀 수 없다")
    void forbidsRepeatingTheSameQuestionShape() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[같은 문제를 다섯 번 내지 마라]")
                .as("무엇이 겹치면 안 되는지를 둘로 나눠 못 박는다")
                .contains("마지막 물음")
                .contains("지문의 첫 문장 틀")
                .as("바꿔 쓸 물음을 나열해 줘야 실제로 바뀐다 — 금지만으로는 안 바뀐다")
                .contains("원인 / 조치 / 먼저 할 확인 / 예상되는 결과 / 판단 / 설명")
                .as("실제로 이렇게 나왔다는 것을 (X) 예시가 보여 준다")
                .contains("설정 이름만 갈아 끼웠다")
                .as("(O)는 장면 없이도 중급이 성립함을 보인다 — 2026-09-17에 예시를 갈았다")
                .contains("다섯 줄 어디에도 실무 장면이 없다");
    }

    /**
     * <b>2026-09-05 신설 — (O) 예시가 전부 상황형이면 "최대 2개"는 이기지 못한다.</b>
     *
     * <p>2026-09-05 배치가 상황형 3개로 나와 {@code SITUATION_MAX_PER_BATCH} 경고에 걸렸다.
     * 상한은 08-25에 이미 숫자로 박혀 있었으니, 원인은 숫자가 아니라 <b>숫자를 이긴 본보기</b>다 —
     * {@code [같은 문제를 다섯 번 내지 마라]}의 (X)/(O) 예시 여섯이 전부 실무 장면이었다.
     * 이 저장소가 반복해 확인한 것이 "추상적 금지는 무시되고 실물 예시는 지켜진다"이므로,
     * 예시가 전부 상황형인 한 상한은 한 줄짜리 부탁으로 남는다.
     *
     * <p>그래서 (O)를 <b>형태 이름이 붙은 다섯 줄 배치</b>로 바꿨다.
     *
     * <p><b>2026-09-17에 그 다섯 줄을 다시 갈았다.</b> 중급에서 상황형이 빠졌는데 본보기의
     * 앞 두 줄이 장면이면, 09-05와 같은 일이 방향만 바꿔 되풀이된다 — 규칙은 "장면을 쓰지
     * 마라"인데 본보기는 장면으로 시작한다. 이제 다섯 줄 <b>어디에도 SITUATION이 없어야</b> 한다.
     * 여기서 세는 것이 그것이다. 문자열 단언만으로는 "SITUATION 줄이 하나 늘었다"를 못 잡는다.
     */
    @Test
    @DisplayName("(O) 예시에 상황형이 하나도 없다 — 본보기가 장면으로 시작하면 금지는 한 줄짜리 부탁이 된다")
    void showsAMixedKindBatchInTheGoodExample() {
        String good = ClaudeProblemGenerator.SYSTEM_PROMPT
                .substring(ClaudeProblemGenerator.SYSTEM_PROMPT.indexOf("(O) COMPARISON"));

        assertThat(good)
                .as("형태 이름을 붙여야 '이게 무슨 형태인지'가 예시에서 읽힌다")
                .contains("(O) COMPARISON")
                .contains("CAUSE").contains("JUDGMENT").contains("SEQUENCE")
                .as("배분을 눈으로 보고도 놓칠까 봐 말로도 한 번 더 짚는다")
                .contains("묻는 행위가 다섯 줄 모두 다르다");

        long situations = good.lines()
                .takeWhile(line -> !line.strip().startsWith("[고급"))
                .filter(line -> line.strip().startsWith("SITUATION") || line.strip().startsWith("(O) SITUATION"))
                .count();
        assertThat(situations)
                .as("중급 본보기에 상황형이 한 줄이라도 있으면 금지와 그림이 어긋난다")
                .isZero();
    }

    /**
     * <b>2026-09-05 신설 — 개수는 요구하면서 광산을 안 알려 주면 상황형으로 채운다.</b>
     *
     * <p>사고 난 배치의 근거 문서에는 비교에 쓸 절과 인과에 쓸 절이 하나씩뿐이었다. 각각을 한
     * 문제가 쓰고 나자 남은 세 자리를 채울 곳이 상황형밖에 없었다 — 상황형은 어느 절을 읽어도
     * 장면을 지어낼 수 있기 때문이다. 그래서 형태마다 {@code 재료:} 줄로 캘 절을 지목했다.
     *
     * <p><b>이 테스트가 진짜로 지키는 것은 지목한 절이 실재하는가다.</b> 없는 절을 가리키면
     * 그 줄은 도움이 아니라 방해가 된다 — 모델이 찾다 실패하고 결국 원래 하던 대로 장면을
     * 짓는다. 그래서 문자열을 견주지 않고 <b>필수 절 목록과 대조</b>한다. 같은 정보가 두 곳에
     * 적혀 갈라지는 것이 이 저장소의 단골 사고이고({@code ProblemItemRule} 클래스 주석),
     * 필수 절 목록이 바뀌는 날 여기가 함께 울어야 한다.
     *
     * <p><b>2026-09-17에 대조 대상이 바뀌었다.</b> 전에는 입문편 필수 절만 봤는데,
     * 2026-09-14에 중급이 심화편으로 옮겨 가면서 <b>그 대조가 거짓을 통과시키고 있었다</b> —
     * {@code ## 왜 필요한가}·{@code ## 자주 하는 오해}는 입문편 필수 절이라 이 테스트는 통과했지만,
     * 중급이 실제로 받는 심화편에는 <b>없는 이름</b>이었다. 09-17 배치가 5개 중 2개만 냈고
     * 그 둘이 다 상황형이었던 원인이 여기다. 이제 중급이 실제로 읽는 본문
     * (심화편 + 입문편에서 오려 붙인 중급 절, {@code DocumentEditionRule.bodyFor})을 기준으로 본다.
     */
    @Test
    @DisplayName("형태마다 캘 절을 지목한다 — 지목한 절은 중급이 실제로 받는 본문에 있어야 한다")
    void pointsEachKindAtSectionsThatEveryDocumentHas() {
        List<String> cited = ClaudeProblemGenerator.SYSTEM_PROMPT.lines()
                .map(String::strip)
                .filter(line -> line.startsWith("재료:"))
                .flatMap(line -> java.util.regex.Pattern.compile("#{2,3}[^·—\n]+").matcher(line).results())
                .map(match -> match.group().strip())
                .toList();

        // 중급이 받는 본문에 실제로 들어 있는 절 이름. 심화편 필수 절 + 오려 붙이는 입문편 절이고,
        // 「용어 한눈에」는 두 편의 프롬프트가 모두 요구하는 절이라 여기에 함께 넣는다.
        List<String> available = new ArrayList<>(ClaudeDocumentGenerator.ADVANCED_REQUIRED_SECTIONS);
        available.addAll(DocumentEditionRule.BEGINNER_SECTIONS_FOR_INTERMEDIATE);
        available.add("### 용어 한눈에");

        assertThat(cited)
                .as("네 형태(b~e)가 각각 캘 곳을 갖는다 — 하나라도 비면 그 형태는 안 나온다")
                .hasSizeGreaterThanOrEqualTo(4)
                .as("없는 절을 가리키면 모델이 찾다 실패하고 결국 장면을 짓는다")
                .allSatisfy(section -> assertThat(available).contains(section));

        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("재료가 없다는 도피로를 닫는다 — 판정형 재료는 어느 문서에나 있다")
                .contains("c는 언제나 낼 수 있다는 뜻이다");
    }

    /**
     * <b>중급 지문이 "아는 사람만 읽히게" 되지 않도록 막는지</b>(2026-09-17).
     *
     * <p>상황형을 뺀 첫 실물에서 나온 문항이 계기다 — "새 컬럼을 채우는 백필을 마이그레이션
     * 스크립트 안에 둘지 별도 배치로 뺄지 판단하는 기준으로 가장 적절한 것은?" 62자짜리
     * 깔끔한 비교형인데 <b>백필을 아는 사람만 읽을 수 있다.</b>
     *
     * <p>원인은 바로 앞 개정의 부작용이다. 상황형 지문은 장면을 그리는 동안 용어가 무엇인지도
     * 함께 알려 줬는데, 장면을 걷어내자 그 설명까지 빠졌다. 중급을 초급 바로 위 한 칸으로
     * 두려던 개정이 정반대로 문턱을 올렸다.
     *
     * <p>여기서 지키는 것은 <b>(O) 본보기가 장면 없이도 읽힌다는 사실</b>이다. 규칙 문장만
     * 남고 본보기가 사라지면 모델은 다시 한 줄짜리 물음으로 돌아간다 — 이 저장소가 예시로
     * 규칙을 가르쳐 온 이유이고, 09-05에 반대 방향으로 이미 겪었다.
     */
    @Test
    @DisplayName("중급 지문은 용어를 먼저 푼다 — 장면을 걷어내니 아는 사람만 읽히는 한 줄이 남았다")
    void requiresIntermediateQuestionsToUnpackTheirTerms() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("[중급 지문 쓰는 법]")
                .as("짧게 쓰는 것과 아는 사람만 읽히게 쓰는 것은 다르다 — 그 구분이 이 블록의 알맹이다")
                .contains("짧게 쓰는 것과 <아는 사람만 읽히게> 쓰는 것은 다르다")
                .as("순서를 못 박지 않으면 용어 풀이가 물음 뒤에 붙는다")
                .contains("무엇 때문에 생기는 일인가 → 그것을 뭐라 부르는가 → 무엇을 묻는가")
                .as("본보기가 없으면 규칙은 한 줄짜리 부탁으로 남는다")
                .contains("(X) 캐시 스탬피드를 막는 방법으로 가장 적절한 것은?")
                .contains("이것을 캐시 스탬피드라 한다. 이를 막는 방법으로 가장 적절한 것은?")
                .as("[용어] 절과 부딪히는 자리를 함께 적지 않으면 모델이 하나를 조용히 버린다")
                .contains("그 용어가 <정답이면 풀지 마라>")
                .as("예시 주제를 그대로 쓰면 모든 중급 지문이 캐시 이야기가 된다")
                .contains("형식만 참고하라. 주제(캐시)는 가져다 쓰지 마라.");
    }

    /**
     * <b>해설이 어느 편의 절인지 밝히게 하는지</b>(2026-09-17).
     *
     * <p>중급이 두 편에서 캐게 되면서 절 이름만으로는 어느 글을 열지 정할 수 없게 됐다 —
     * {@code ## 용어 한눈에}는 두 편에 다 있다. 실물 다섯 건이 모두 "(문서의 ○○ 절을 다시
     * 읽어 보라)"였고, 그중 하나는 입문편 절인데 근거 링크는 심화편으로 가 있었다.
     *
     * <p>예시를 두 개 준 이유: 하나만 주면 그 편으로 쏠린다. 이 저장소가 예시로 규칙을
     * 가르쳐 온 방식 그대로이고, 편이 둘이니 본보기도 둘이어야 한다.
     */
    @Test
    @DisplayName("해설이 어느 편의 절인지 밝히게 한다 — 같은 이름의 절이 두 편에 다 있다")
    void requiresEditionInTheSectionPointer() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("<어느 편의 절인지를 반드시 함께 적는다>")
                .as("왜 그런지를 줘야 지켜진다 — 이 저장소의 오랜 방식")
                .contains("같은 이름의 절이 두 편에 다 있다")
                .as("편이 둘이니 본보기도 둘이어야 한쪽으로 쏠리지 않는다")
                .contains("(심화편의 '어떤 때 통하지 않는가' 절을 다시 읽어 보라)")
                .contains("(입문편의 '왜 이렇게 설계됐는가' 절을 다시 읽어 보라)")
                .as("붙여 온 부분의 표시와 같은 글자여야 모델이 어느 쪽인지 가린다")
                .contains(DocumentEditionRule.BEGINNER_EXCERPT_HEADER.strip());
    }

    /**
     * 근거 문서가 <b>어느 편인지</b>를 프롬프트가 알려 주는지(2026-10-03).
     *
     * <p>편을 적으라고 요구하면서 그 문서가 어느 편인지는 알려 주지 않았다. 초급 배치 셋
     * (09-24·09-28·10-02) 21건이 전부 "(이 글의 '…' 절을 다시 읽어 보라)"로 나왔다 —
     * 시스템 프롬프트가 근거 문서를 "이 글"이라 부른 말을 그대로 옮긴 것이다.
     */
    @Test
    @DisplayName("근거 문서가 어느 편인지 알려 준다 — 모르면 '이 글의'로 쓴다")
    void tellsWhichEditionTheSourceDocumentIs() {
        String edition = ClaudeDocumentGenerator.editionOf(DOC.contentMd()).getDisplayName();

        assertThat(prompt(Difficulty.BEGINNER, DOC)).contains("편: " + edition);
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .as("편을 어디서 읽는지 알려 줘야 한다")
                .contains("'편:' 줄")
                .as("근거 문서를 '이 글'이라 부르면 해설이 그 말을 옮긴다")
                .doesNotContain("이 글의 편이다");

        SourceDocument uploaded = new SourceDocument("wiki", "사내 위키", "# 위키\n본문",
                SourceDocument.Kind.UPLOADED);
        assertThat(prompt(Difficulty.BEGINNER, uploaded))
                .as("올린 문서에는 편이 없다")
                .doesNotContain("편: ");
    }

    /**
     * <b>형태 배분을 숫자로 못 박았는지</b>(2026-09-17).
     *
     * <p>상한 한 줄("최대 2개")은 09-05부터 있었는데 09-17 실물이 상황형 3개로 나왔다.
     * 상한은 <b>넘지 말라</b>고만 말할 뿐 나머지 셋을 무엇으로 채울지는 말하지 않는다.
     * 이 프롬프트에서 실제로 지켜진 지시는 늘 <b>숫자가 박힌 쪽</b>이었다(고급 재료 개수,
     * 해설 분량, 새 용어 예산). 그래서 배분도 숫자로 적었다.
     */
    @Test
    @DisplayName("형태 배분을 숫자로 적는다 — 상한만으로는 09-17에 상황형 3개가 나왔다")
    void pinsTheKindBalanceWithNumbers() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("<형태 배분>")
                .as("다섯 자리를 무엇으로 채우는지가 적혀 있어야 한다")
                .contains("비교 2 · 인과 1 · 판정 1 · 순서 1")
                .as("개수가 줄어드는 날에도 따를 배분이 있어야 한다")
                .contains("셋이면 비교 1 · 인과 1 · 판정 1")
                .as("순서형만은 재료가 있는 주제에만 있다 — 없으면 억지로 만든다")
                .contains("순서가 결과를 가르는 주제에만 그 재료가 있다")
                .as("고급 상한은 검증기 상수와 같은 숫자여야 한다")
                .contains("[고급도 형태를 섞어라] — SITUATION은 최대 %d개"
                        .formatted(ProblemItemRule.ADVANCED_SITUATION_MAX));
    }

    /**
     * <b>객관식 순서형의 모양을 적었는지</b>(2026-10-11).
     *
     * <p>opus-5-5로 올린 뒤 객관식 배치의 순서형 5개 중 3개가 순서 배열 유형의 모양으로 왔다
     * (보기 넷이 단계, correct 전부 false, answer "2|4|1|3"). 정답 보기가 없어 들여올 때 버려진다.
     */
    @Test
    @DisplayName("객관식 순서형은 보기 하나가 순서 하나다 — 단계를 보기로 쪼개면 버려진다")
    void tellsHowASequenceQuestionLooksInMultipleChoice() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("객관식이면 <보기 하나가 순서 하나>다")
                .as("어긋난 모양이 어느 유형의 것인지와 그 대가를 함께 적는다")
                .contains("<순서 배열> 유형의 형식이다")
                .contains("정답 보기가 없어 그 문제는 버려진다");
    }

    /**
     * <b>2026-08-25 신설 — 사람이 형태를 지목했을 때.</b>
     *
     * <p>중급에 다섯 형태를 열었더니 실물이 세 번 연속 상황형으로만 나왔다. 모델이 게을러서가
     * 아니라 상황 재료가 가장 풍부해서다 — 아무 말 없으면 늘 그쪽이 이긴다. 그래서 지목 인자를
     * 붙였고, 여기서 지키는 것은 <b>지목이 프롬프트에 실제로 실리는가</b>와
     * <b>배분 규칙을 함께 끄는가</b>다.
     *
     * <p>둘째가 특히 중요하다. 시스템 프롬프트의 "SITUATION 최소 2개"가 살아 있는 채로
     * "JUDGMENT로만 내라"를 주면 두 지시가 정면으로 부딪히고, 그러면 모델이 둘 중 하나를
     * <b>조용히</b> 버린다 — {@code [용어]}·{@code [제목]} 절에서 이미 두 번 겪은 실패다.
     */
    @Test
    @DisplayName("형태를 지목하면 조건 줄에 실리고 배분 규칙은 함께 꺼진다 — 두 지시가 부딪히면 하나가 조용히 버려진다")
    void pinsRequestedQuestionKindAndDisablesTheBalanceRule() {
        String pinned = generator.buildPrompt(TestDomains.SECURITY, Difficulty.INTERMEDIATE,
                ProblemType.MULTIPLE_CHOICE, 1, List.of(), List.of(), DOC, QuestionKind.JUDGMENT);

        assertThat(pinned)
                .as("questionKind에 그대로 적을 값이라 enum 이름이 실려야 한다")
                .contains("JUDGMENT")
                .as("사람이 읽을 이름도 함께 — 조건 줄은 사람도 본다")
                .contains("진술 판정")
                .as("'이것도 낼 수 있다'가 아니라 '이것만 낸다'여야 한다")
                .contains("로만 낸다")
                .as("배분 규칙을 끄지 않으면 두 지시가 부딪힌다")
                .contains("이번에는 적용하지 마라 — 사람이 형태를 직접 골랐다")
                .as("배분은 껐어도 문형 반복 금지는 살아 있어야 한다 — 형태가 같을수록 더 겹친다")
                .contains("[같은 문제를 다섯 번 내지 마라]는 그대로 지켜라");

        assertThat(prompt(Difficulty.INTERMEDIATE, ADVANCED_DOC))
                .as("지목이 없으면 그 줄 자체가 없어야 한다 — 배치의 기본 동작을 건드리지 않는다")
                .doesNotContain("묻는 형태:");
    }

    /** 문서의 손그림 요청은 사람에게 남긴 메모다. 화면에 없는 내용으로 문제가 나오면 안 된다(2026-11-15). */
    @Test
    @DisplayName("근거 문서의 손그림 요청 줄은 프롬프트에 실리지 않는다 — 학습자 화면에는 없는 메모다")
    void stripsFigureRequestsFromSourceDocument() {
        SourceDocument withRequest = new SourceDocument("nat", "NAT", """
                # NAT

                ## 무엇인가
                공유기가 보내는 주소를 바꾼다.

                ```mermaid
                flowchart LR
                  %% 손그림: 바뀌기 전·후 봉투 두 장
                  A["노트북"] --> R["공유기"]
                ```
                """);

        assertThat(prompt(Difficulty.BEGINNER, withRequest))
                .contains("A[\"노트북\"] --> R[\"공유기\"]")
                .doesNotContain("손그림")
                .doesNotContain("봉투 두 장");
    }

    private String prompt(Difficulty difficulty, SourceDocument source) {
        return generator.buildPrompt(TestDomains.SECURITY, difficulty, ProblemType.MULTIPLE_CHOICE,
                5, List.of(), List.of(), source, null);
    }

    /**
     * Task 2 — 생성기가 {@link DomainHints}를 주입받는다(docs/21).
     *
     * <p>여기서 지키는 것은 "설정에서 온 힌트가 내장값을 <b>덮어쓰는가</b>"다. 이전에는
     * {@code domainHint(Domain)}가 switch로 코드에 박혀 있어, 힌트 문구를 고치려면 재배포가
     * 필요했다. 관리자 화면에서 고친 값이 재배포 없이 프롬프트에 실려야 그 화면이 의미가 있다.
     *
     * <p><b>Task 4에서 {@code DomainHints}를 직접 받던 생성자를 지웠다</b> — 힌트만 갈아 끼우고
     * 분야 이름은 여전히 {@code DefaultDomains}에서 읽는 낡은 경로였다(그 경로가 바로
     * "화면에서 이름을 바꿔도 프롬프트는 옛 이름" 버그의 원인, 스펙 6절). 지금은 이름·힌트가
     * 항상 같은 {@link DomainCatalog} 한 벌에서 나온다. 여기서는 그 카탈로그를 즉석에서
     * 감싸 힌트만 바꿔치기한다 — 이름 쪽은 {@link DefaultDomains}에 그대로 위임한다.
     */
    @Test
    @DisplayName("주입한 힌트가 프롬프트에 실린다 — 재배포 없이 경계를 고칠 수 있어야 한다")
    void injectedHintAppearsInPrompt() {
        DomainHints injected = DomainHints.of(Map.of(TestDomains.NETWORK, "TCP 혼잡 제어 위주"));
        ClaudeProblemGenerator custom = new ClaudeProblemGenerator("claude-opus-5", new DomainCatalog() {
            @Override
            public List<DomainEntry> all() {
                return DefaultDomains.catalog().all();
            }

            @Override
            public List<DomainCode> enabled() {
                return DefaultDomains.codes();
            }

            @Override
            public String displayName(DomainCode code) {
                return DefaultDomains.displayName(code);
            }

            @Override
            public DomainHints hints() {
                return injected;
            }

            @Override
            public boolean exists(DomainCode code) {
                return DefaultDomains.isKnown(code);
            }
        });

        String prompt = custom.buildPrompt(TestDomains.NETWORK, Difficulty.BEGINNER,
                ProblemType.MULTIPLE_CHOICE, 1, List.of(), List.of(), null, null);

        assertThat(prompt).contains("(TCP 혼잡 제어 위주)");
    }

    /**
     * <b>설정이 없는 환경(테스트·평가 CLI)이 지금과 똑같이 동작해야 한다.</b> 한 인자 생성자가
     * {@link DomainHints#BUILT_IN}으로 위임하는 동작을 검증한다 — 이게 깨지면 여섯 호출부가
     * 전부 조용히 힌트를 잃는다.
     */
    @Test
    @DisplayName("힌트를 안 주면 내장값으로 돈다 — 설정이 없는 환경에서도 지금과 같아야 한다")
    void fallsBackToBuiltInHints() {
        String prompt = generator.buildPrompt(TestDomains.BACKEND_FRAMEWORK, Difficulty.BEGINNER,
                ProblemType.MULTIPLE_CHOICE, 1, List.of(), List.of(), null, null);

        assertThat(prompt).contains("Spring DI/IoC");
    }

    @Test
    @DisplayName("개념편으로 내는 초급은 정의·동작 원리·「하지 않는 일」을 쓰라고 지목하고, 입문편 절 이름은 넣지 않는다")
    void conceptBeginnerFocus() {
        SourceDocument concept = new SourceDocument("lock-concept", "데드락",
                "# 데드락\n\n## 개념 정의 — 금고실\n\n본문\n", SourceDocument.Kind.GENERATED);

        assertThat(prompt(Difficulty.BEGINNER, concept))
                .contains("편: 개념편").contains(ClaudeProblemGenerator.CONCEPT_SOURCE_FOCUS)
                .doesNotContain("'## 바탕이 되는 개념' 절");
        assertThat(project.study.study_project.llm.support.DifficultyMaterialRule.hasMaterialFor(concept.contentMd(), Difficulty.BEGINNER)).isTrue();
    }

    @Test
    @DisplayName("보기는 평서문으로 쓰라고 한다 — 「~인지」 꼴 보기는 무엇을 주장하는지 흐리다(초안 7765·7766)")
    void requiresDeclarativeChoices() {
        assertThat(ClaudeProblemGenerator.SYSTEM_PROMPT)
                .contains("보기는 참·거짓이 갈리는 평서문으로 쓴다")
                .contains("기준과 그 기준에 따른 결정을 한 문장에 함께 쓴다");
    }

}
