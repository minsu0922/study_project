package project.study.study_project.llm.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.TestDomains;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.document.support.FigureRequests;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.support.DocumentDraftValidator;
import project.study.study_project.llm.support.TopicBrief;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 문서 생성 프롬프트 조립 테스트 — docs/15.
 *
 * <p><b>Claude를 부르지 않는다.</b> 검증 대상은 "모델이 좋은 문서를 쓰는가"가 아니라
 * <b>우리가 준 재료가 실제로 프롬프트에 실리는가</b>다. 이건 API 없이 확인할 수 있고,
 * 실제 문서 품질은 사람이 검수하면서 판단할 몫이다.
 *
 * <p>이 테스트가 지키는 것은 <b>조용히 무력해지는 실패</b>다. 주제를 지정했는데 프롬프트에
 * 안 실리면 모델은 그냥 아무 주제나 쓰고, 회피 목록이 안 실리면 이미 있는 문서를 또 쓴다.
 * 둘 다 오류 없이 그럴듯한 결과가 나와서 <b>검수 단계에서도 눈치채기 어렵다</b> —
 * "왜 내가 지정한 주제가 아니지?"를 몇 번 겪고서야 알게 되는 종류다.
 */
class ClaudeDocumentGeneratorTest {

    private final ClaudeDocumentGenerator generator = new ClaudeDocumentGenerator("claude-opus-5");

    @Test
    @DisplayName("주제 범위를 주면 '그 안에서 하나 골라 쓰라'는 지시가 실린다 — 범위 전체를 개괄하면 안 된다")
    void includesGivenTopicAsRange() {
        String prompt = generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어", List.of(), List.of());

        assertThat(prompt).contains("주제 범위: TCP 혼잡 제어");
        assertThat(prompt).as("범위일 때는 '이 주제로 써라'가 아니라 '이 안에서 골라라'여야 한다")
                .contains("이 범위 안에서");
    }

    /**
     * 로드맵 주제는 이미 한 편 크기다(2026-10-29). "범위 안에서 골라라"를 그대로 주면 모델이
     * 한 번 더 좁혀 엉뚱한 세부 주제를 쓰고, 기존 문서와 겹치지 말라는 규칙에 밀려 피해 간다.
     */
    @Test
    @DisplayName("작성 지시가 있으면 주제를 그대로 쓰라고 시키고, 네 칸을 싣는다")
    void writesGivenTopicWhenBriefPresent() {
        TopicBrief brief = TopicBrief.parse("""
                핵심 개념: 인덱스, 풀 스캔
                설명할 것: 없으면 어떻게 찾나 / 왜 쓰기는 느려지나
                다루지 않을 것: B+트리 구조
                """);

        String prompt = generator.buildPrompt(TestDomains.DATABASE, "인덱스 — 1.8초가 16ms로", brief,
                List.of("[데이터베이스] 인덱스 심화"), List.of());

        assertThat(prompt).contains("주제: 인덱스 — 1.8초가 16ms로");
        assertThat(prompt).contains("[작성 지시]").contains("핵심 개념: 인덱스, 풀 스캔")
                .contains("설명할 것: 없으면").contains("다루지 않을 것: B+트리");
        assertThat(prompt).as("범위에서 다시 고르면 안 된다").doesNotContain("이 범위 안에서");
        assertThat(prompt).as("기존 문서가 있어도 이 주제를 쓴다").contains("그래도 이 주제를 쓴다");
        assertThat(prompt).as("독자 수준은 공통 문구로 한 번").contains("비전공자");
    }

    @Test
    @DisplayName("심화편 지시에는 '설명할 것'이 빠진다 — 입문편과 같은 글이 또 나오지 않게")
    void advancedPromptCarriesBriefWithoutQuestions() {
        TopicBrief brief = TopicBrief.parse("""
                핵심 개념: 영속성 컨텍스트, 변경 감지
                설명할 것: 어디에 보관되나
                """);
        GeneratedDocumentItem beginner = new GeneratedDocumentItem(
                "영속성 컨텍스트", "persistence-context", "# 영속성 컨텍스트\n본문", List.of("jpa"));

        String prompt = generator.buildAdvancedPrompt(TestDomains.BACKEND_FRAMEWORK, beginner, brief, List.of());

        assertThat(prompt).contains("[작성 지시]").contains("핵심 개념: 영속성 컨텍스트, 변경 감지");
        assertThat(prompt).doesNotContain("설명할 것");
    }

    /**
     * 2026-10-29 실물: 심화편이 NAT·타임아웃·재시도로 넓어져 로드맵 뒤 주제와 겹쳤다.
     * 질문 목록을 안 주는 대신 뒤 편 이름을 주고 깊게 들어가지 못하게 한다.
     */
    @Test
    @DisplayName("심화편에 뒤 편 주제가 실리고, 이름만 꺼내라는 지시가 붙는다")
    void advancedPromptFencesOffLaterTopics() {
        TopicBrief brief = TopicBrief.parse("핵심 개념: 서버\n설명할 것: 어디에 있나")
                .withLaterTopics(List.of("공인 IP와 사설 IP", "타임아웃과 서킷 브레이커"));
        GeneratedDocumentItem beginner = new GeneratedDocumentItem("서버", "server", "# 서버\n본문", List.of());

        String prompt = generator.buildAdvancedPrompt(TestDomains.CLOUD_INFRA, beginner, brief, List.of());

        assertThat(prompt).contains("뒤 편이 다룰 주제: 공인 IP와 사설 IP, 타임아웃과 서킷 브레이커");
        assertThat(prompt).contains("뒤 편이 다룰 주제는 이름만 꺼내고 설명하지 마라");
    }

    /** SR #202: 옛 메모 주제(지시 형식 아님)는 [작성 지시]가 없어 뒤 편 경계도 빠졌다 */
    @Test
    @DisplayName("메모가 지시 형식이 아니어도 심화편에 뒤 편 주제와 경계 지시가 실린다")
    void advancedPromptFencesOffLaterTopicsWithoutMemo() {
        TopicBrief brief = TopicBrief.withTopicBoxes(TopicBrief.parse("옛 작업 기록"), null, "심화 상자")
                .withLaterTopics(List.of("가상 메모리와 페이징"));
        GeneratedDocumentItem beginner = new GeneratedDocumentItem("운영체제", "os", "# 운영체제\n본문", List.of());

        String prompt = generator.buildAdvancedPrompt(TestDomains.CLOUD_INFRA, beginner, brief, List.of());

        assertThat(prompt).doesNotContain("[작성 지시]")
                .contains("뒤 편이 다룰 주제: 가상 메모리와 페이징")
                .contains("뒤 편이 다룰 주제는 이름만 꺼내고 설명하지 마라")
                .contains("이 주제들이 푸는 개념(그 글의 핵심 용어)도 같다");
    }

    @Test
    @DisplayName("심화편 새 용어는 8개까지다 — 1110 심화편이 13개로 어려워졌다(SR #202)")
    void advancedCapsNewTerms() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .contains("[새 용어] — 한 글에 8개까지")
                .contains("이름과 한 줄 뜻만 쓰고 동작은 풀지 않는다")
                .doesNotContain("상한은 두지 않는다");
    }

    /** 2026-11-24 모델 자동 선택을 없앴다. 주제 없이 부르면 글의 주제도 없는 문서가 나온다 */
    @Test
    @DisplayName("주제가 비면 프롬프트를 만들지 않는다 — 모델이 주제를 고르는 길은 없앴다")
    void rejectsMissingTopic() {
        assertThatThrownBy(() -> generator.buildPrompt(TestDomains.NETWORK, null, List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> generator.buildPrompt(TestDomains.NETWORK, "   ", List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 범위는 여러 번 쓰인다(V11). 그때마다 같은 주제가 나오면 우물을 파는 뜻이 없으므로,
     * "이미 문서가 있는 주제와 겹치지 마라"가 <b>범위를 줬을 때도</b> 실려야 한다.
     */
    @Test
    @DisplayName("범위를 줄 때 '아직 안 다룬 것을 고르라'가 함께 실린다 — 같은 범위가 계속 돌아온다")
    void asksToPickUncoveredTopicWithinRange() {
        String prompt = generator.buildPrompt(TestDomains.BACKEND_FRAMEWORK, "Spring 트랜잭션", List.of(), List.of());

        assertThat(prompt).contains("[주제 선정 원칙]");
        assertThat(prompt).contains("범위 전체를 개괄하지 마라");
        assertThat(prompt).as("겹침 판정을 제목 일치에서 <같은 분야의 메커니즘>까지 넓혔다")
                .contains("그 문서가 다룬 메커니즘과 겹치는 것도 고르지 않는다");
        assertThat(prompt).as("'한 편 크기'를 감이 아니라 판정 가능한 절차로 준다")
                .contains("물음표 하나로 끝나지 않으면 아직 넓다");
        assertThat(prompt).as("시스템 프롬프트가 분량을 정하지 않으므로 글자 수로 좁음을 재지 않는다")
                .doesNotContain("11,000~14,000자");
        assertThat(prompt).as("예시 주제를 그대로 쓰는 것은 막아야 한다")
                .contains("주제(캐시)는 가져다 쓰지 마라");
    }

    /**
     * <b>주제 선정 예시가 어느 분야에도 기울지 않는지.</b>
     *
     * <p>이 저장소는 "예시가 규칙을 이긴다"를 두 번 확인했다(8/15 하이픈 사고, 8/18 절 형식).
     * 그래서 (X) 예시에 특정 분야의 주제를 쓰면 <b>다른 분야 요청에도 그 분야 냄새가 실린다</b>.
     * 실제로 이 블록은 처음에 데이터베이스 예시(기본키·외래키)로 들어왔다가 중립 주제로 바뀌었다.
     *
     * <p>여기서 지키는 것은 특정 낱말이 아니라 <b>기울지 않았다는 사실</b>이다. 다음에 예시를
     * 손볼 때 그때 다루던 주제를 그대로 적어 넣기 쉬운데, 증상이 조용하다 —
     * 문서는 멀쩡히 나오고 주제만 조금씩 한쪽으로 쏠린다.
     */
    @Test
    @DisplayName("주제 선정 예시가 특정 분야로 기울지 않는다 — 예시가 규칙을 이기므로 주제까지 끌고 간다")
    void topicPickingExamplesStayNeutral() {
        String prompt = generator.buildPrompt(TestDomains.OS, "프로세스와 스레드", List.of(), List.of());

        assertThat(prompt)
                .as("시스템 프롬프트가 이미 예시 주제로 쓰는 캐시라 '이건 예시일 뿐'이 뚜렷하다")
                .contains("(X) 캐시는 무엇이고 어떻게 무효화하는가")
                .as("이 요청의 분야(운영체제)와 무관한 예시여야 한다")
                .doesNotContain("기본키")
                .doesNotContain("외래키");

        // 2026-09-04: [제목] 예시만 스레드로 남아 있었다. 예시 주제에는 "가져다 쓰지 마라"가
        // 따라붙는데, 그러면 <그 주제를 지정한 요청>과 정면으로 부딪힌다 — 실제로 스레드
        // 주제를 다시 뽑으려다 걸렸다. 예시가 규칙을 이기므로 금지도 함께 실려 나간다.
        // 세 예시 블록이 모두 캐시를 쓰는 것은 우연이 아니라 <한 주제로 몰아 두려는> 것이다.
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("예시에 쓴 주제는 '가져다 쓰지 마라'가 붙어 그 주제를 지정할 수 없게 된다")
                .doesNotContain("주제(스레드)는 가져다 쓰지 마라")
                // 2026-09-17에 [제목] 예시가 의문문에서 명사구로 뒤집혔다(아래 pinsNounPhraseTitleRule).
                // 여기서 지키는 것은 문구가 아니라 <예시 주제가 여전히 캐시 하나로 몰려 있다>는 사실이다.
                .as("[제목] 예시도 나머지 두 블록과 같은 중립 주제를 쓴다")
                .contains("(O) 캐시에 담긴 값이 낡았는지 판별하는 방식");
    }

    @Test
    @DisplayName("기존 문서 제목이 중복 회피 목록으로 실린다 — 없으면 있는 주제를 또 쓴다")
    void includesAvoidTitles() {
        String prompt = generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어",
                List.of("TCP 3-way 핸드셰이크와 연결 종료", "HTTP와 HTTPS — 무엇이 다른가"), List.of());

        assertThat(prompt).contains("이미 문서가 있는 주제");
        assertThat(prompt).contains("TCP 3-way 핸드셰이크와 연결 종료");
        assertThat(prompt).contains("HTTP와 HTTPS — 무엇이 다른가");
    }

    @Test
    @DisplayName("기존 태그가 실린다 — 없으면 tcp/TCP/tcp-handshake처럼 비슷한 태그가 계속 늘어난다")
    void includesPreferredTags() {
        String prompt = generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어", List.of(), List.of("tcp", "http"));

        assertThat(prompt).contains("기존 태그: tcp, http");
    }

    @Test
    @DisplayName("태그 목록을 줄 때는 '새 태그 남발 금지'가 함께 실린다 — 1차 실물이 태그 3개를 전부 새로 만들었다")
    void limitsNewTagsWhenPreferredTagsGiven() {
        String prompt = generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어", List.of(), List.of("tcp", "http"));

        assertThat(prompt).contains("[태그 부여 규칙]");
        assertThat(prompt).contains("새로 만들되 1개까지다");
        assertThat(prompt).as("진짜 막아야 하는 건 개수가 아니라 같은 개념이 여러 이름으로 갈라지는 것")
                .contains("뜻이 겹치는 태그는 만들지 않는다");
    }

    @Test
    @DisplayName("목록이 비어 있으면 그 블록 자체를 넣지 않는다 — 빈 제목만 남으면 토큰 낭비다")
    void omitsEmptyBlocks() {
        String prompt = generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어", List.of(), List.of());

        assertThat(prompt).doesNotContain("이미 문서가 있는 주제");
        assertThat(prompt).doesNotContain("[태그 부여 규칙]");
    }

    @Test
    @DisplayName("스프링·백엔드와 언어·런타임은 경계 힌트가 붙는다 — 둘 다 'Java 관련'이라 헷갈린다")
    void addsDomainHintForConfusablePair() {
        assertThat(generator.buildPrompt(TestDomains.BACKEND_FRAMEWORK, "TCP 혼잡 제어", List.of(), List.of()))
                .contains("순수 JVM/GC 주제는 제외");
        assertThat(generator.buildPrompt(TestDomains.LANGUAGE_RUNTIME, "TCP 혼잡 제어", List.of(), List.of()))
                .contains("프레임워크 주제는 제외");
        assertThat(generator.buildPrompt(TestDomains.NETWORK, "TCP 혼잡 제어", List.of(), List.of()))
                .as("경계가 헷갈리지 않는 분야에는 군더더기를 붙이지 않는다")
                .doesNotContain("제외)");
    }

    /**
     * <b>왜 시스템 프롬프트 본문까지 테스트하는가.</b> 보통 프롬프트 문구는 테스트 대상이 아니다.
     * 여기서 보는 건 문구의 좋고 나쁨이 아니라 <b>두 곳에 적힌 같은 정보가 어긋나는 것</b>이다.
     *
     * <p>{@code REQUIRED_SECTIONS}는 1단계-B에서 "이 섹션이 없는 문서는 반려" 검증에 쓸 목록이다.
     * 누군가 프롬프트의 섹션 제목만 바꾸면 모델은 새 제목으로 쓰고 검증기는 옛 제목을 찾으므로
     * <b>멀쩡한 문서가 전부 반려된다</b>. 반대로 목록만 바꾸면 빈껍데기가 통과한다.
     * 둘 다 예외 없이 조용히 일어나서, 이 테스트가 없으면 한참 뒤에야 알게 된다.
     */
    @Test
    @DisplayName("필수 섹션 목록과 프롬프트의 섹션 제목이 일치한다 — 어긋나면 검증기가 헛돈다")
    void requiredSectionsMatchPrompt() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_REQUIRED_SECTIONS)
                .allSatisfy(section -> assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                        .as("프롬프트 [문서 구조]에 '%s'가 있어야 한다", section)
                        .contains(section));
    }

    @Test
    @DisplayName("면접 질문 섹션과 용어 정의 규칙이 프롬프트에 살아 있다 — 1차 실물에서 빠졌던 두 가지")
    void keepsInterviewQuestionAndTerminologyRules() {
        // 2026-09-03: 면접 질문 절은 심화편으로 갔다. 입문편에 남기면 고급 재료 판정이
        // 입문편에서도 통과해 어느 편을 근거로 썼는지 가릴 수 없게 된다.
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("면접 질문은 학습용이자 고급 문제 생성의 재료다")
                .contains("## 면접에서 이렇게 물어본다");

        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("용어를 정의 없이 지나가면 초급 재료가 통째로 비는 셈이 된다")
                .contains("[용어 다루기]")
                .as("SR #182 읽는 본문 상한만 적는다 — 채우기 글을 부른 것은 하한·목표치였다(2026-11-13)")
                .contains("읽는 본문은 6,000자를 넘기지 마라. 상한일 뿐 목표가 아니다")
                .contains("절마다 쓸 개수도 정했다")
                .doesNotContain("11,000~14,000자")
                .as("면접 질문 절은 심화편이 쓴다 — 두 편에 다 있으면 재료 판정이 갈리지 않는다")
                .doesNotContain("## 면접에서 이렇게 물어본다\n");
    }

    /**
     * <b>2026-08-18 개정의 핵심 셋을 못 박는다.</b> 사용자가 8/18 고급 문제를 읽고
     * "모르는 용어가 설명 없이 나온다"고 지적했고, 8/15 실물을 세어 보니 정의된 용어는
     * {@code ## 무엇인가}의 5개뿐이었다. 뒤쪽 절에서 처음 나온 잠금·격리 용어 아홉 개는
     * 정의 없이 지나갔다.
     *
     * <p><b>규칙이 없어서가 아니었다는 것이 이 테스트를 만든 이유다.</b> [용어 다루기]에는
     * 이미 "정의 없이 지나가는 용어가 하나도 없어야 한다"가 있었다. 안 지켜진 원인은
     * <b>지면과 형식</b>이었으므로 고친 것도 지면과 형식이다 — 용어 표를 둘 자리를 만들고,
     * 세 줄로 못 박힌 절에 네 번째 줄을 열어 줬다.
     *
     * <p>그래서 여기서 지키는 것은 문구가 아니라 <b>자리</b>다. 다음에 프롬프트를 다듬다가
     * 이 셋 중 하나가 빠지면 증상은 조용하다 — 문서는 멀쩡히 생성되고 검증도 대부분 통과하며,
     * 사흘 뒤 문제를 읽는 사람만 다시 막힌다.
     */
    @Test
    @DisplayName("용어를 둘 자리가 프롬프트에 있다 — 규칙을 세게 적는 것만으로는 안 지켜졌다")
    void makesRoomForTerminology() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("읽고 나서 되짚는 복습표 — 2026-09-03에 '새 용어를 미리 올리는 자리'에서 뒤집혔다")
                .contains("## 용어 한눈에")
                .contains("| 용어 | 한 줄 뜻 | 언제 쓰나 |")
                .contains("<이 글에서 이미 정의한 용어만> 올린다")
                .as("이름을 풀어 쓴 것으로 정의를 대신하면 뜻이 전달되지 않는다")
                .contains("이름만으로 동작을 알 수 없는 용어")
                .as("SQL 구문이 세 번 나오도록 뜻이 없었다")
                .contains("SQL 구문·명령을 쓰면 그것이 무엇을 하는지 한 줄로 붙인다");

        // 2026-09-04: "네 줄"이 "세 문장 + 하이픈 한 줄"로 바뀌었다. 줄은 개행으로 세고
        // 문장은 마침표로 세는데, 한 줄에 두세 문장을 욱여넣는 것을 막으려고 단위를 바꿨다.
        // 지키는 것은 문구가 아니라 <새 용어 정의를 붙일 자리가 열려 있다>는 사실이다.
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("가장 어려운 용어가 처음 나오는 절인데 정의를 붙일 자리가 없으면 그냥 지나간다")
                .contains("다리 문장 한 줄과 하이픈 정의 한 줄을 붙인다")
                .as("입문편이 푼 용어를 다시 푸는 것이 이 편의 가장 큰 낭비다")
                .contains("입문편이 이미 푼 용어는 넣지 마라");
    }

    /**
     * <b>심화편 요약·용어 표·오해가 합쳐진 자리에 있는지</b>(2026-11-22).
     *
     * <p>글 끝 복습 자리를 「심화편 정리」 하나로 모았다. 오해 모음은 SR #174에서 뺐다.
     * 고급 재료인 「어떤 때 통하지 않는가」에는 장면만 남는다.
     */
    @Test
    @DisplayName("심화편은 오해 모음 없이 요약과 용어 표를 「심화편 정리」에 둔다")
    void advancedMergedSectionsSitInOrder() {
        String prompt = ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT;

        assertThat(prompt)
                .doesNotContain("\n## 핵심 요약\n")
                .doesNotContain("\n## 용어 한눈에\n")
                .doesNotContain("\n## 면접 한 줄 요약\n")
                .contains("\n## 심화편 정리\n");

        int failure = prompt.indexOf("\n## 어떤 때 통하지 않는가\n");
        int interview = prompt.indexOf("\n## 면접에서 이렇게 물어본다\n");
        int summary = prompt.indexOf("\n## 심화편 정리\n");
        int glossary = prompt.indexOf("\"### 용어 한눈에\"를 둔다");

        assertThat(failure).isPositive().isLessThan(interview);
        assertThat(prompt).as("SR #174 오해는 입문편 「헷갈리기 쉬운 점」이 맡는다").doesNotContain("\"### 흔한 오해\"");
        assertThat(glossary).as("용어 표는 정리 아래").isGreaterThan(summary);
    }

    /**
     * <b>표가 설명을 대신하지 못하게 막는다.</b> 입문편에는 이 걱정을 검증기가 맡고 있다
     * ({@code checkGlossaryIsReview}: 표의 용어가 본문에 먼저 나왔는지 센다). 심화편은 표가
     * 글 앞머리로 왔으니 그 검사를 쓸 수 없다 — 여기서는 표가 먼저 나오는 것이 정상이다.
     *
     * <p>그래서 같은 걱정을 프롬프트로 막는다. 막지 않으면 표가 <b>못 다 한 설명을 몰아넣는
     * 자리</b>가 된다. 한 줄 뜻만 표에 적고 본문에서는 이름만 쓰는 글이 되는데, 그러면
     * 독자는 열두 줄을 외우고 와야 본문이 읽히는 셈이다.
     */
    @Test
    @DisplayName("표는 설명을 대신하지 못한다고 못 박는다 — 앞머리로 옮기면 여기가 설명 창고가 된다")
    void advancedGlossaryDoesNotReplaceProse() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .contains("표는 설명을 대신하지 못한다");
    }

    /**
     * <b>본문에 frontmatter를 시키지 않는지</b>(2026-09-04).
     *
     * <p>이 파이프라인은 title·slug·tags를 마크다운 머리말이 아니라 <b>구조화 출력 필드</b>로
     * 받는다({@code GeneratedDocumentItem}). 프롬프트가 {@code ---} 블록을 요구하면
     * {@code contentMd} 첫 줄에 {@code title: "..."}이 <b>글자 그대로</b> 들어가고, 문서 화면은
     * 그 마크다운을 그대로 렌더링하므로 독자에게 보인다.
     *
     * <p>예외도 검증 실패도 나지 않는다 — 필드는 필드대로 채워지고 본문만 지저분해진다.
     * 그래서 사람이 문서를 열어 보기 전까지 아무도 모른다.
     */
    @Test
    @DisplayName("본문 머리말 블록을 시키지 않는다 — title/slug/tags는 구조화 출력 필드의 몫이다")
    void doesNotAskForFrontmatterInBody() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("본문 맨 위 --- 블록은 화면에 글자로 찍힌다")
                .contains("본문 맨 위에 --- 로 감싼 머리말 블록을 쓰지 마라")
                .as("머리말 예시가 있으면 예시가 규칙을 이긴다")
                .doesNotContain("slug: \"")
                .doesNotContain("title: \"");
    }

    /**
     * <b>2026-09-03 개정의 핵심 — 용어 폭증을 만든 지시를 뒤집었는지.</b>
     *
     * <p>09-03 실물에서 레지스터가 12번, 시그널이 13번 나오는데 둘 다 정의가 없었다.
     * 원인은 규칙이 없어서가 아니라 <b>「용어 한눈에」가 새 용어 10개를 강제</b>했기 때문이다
     * ("10행 이상 … 앞에서 이미 정의한 용어로 채우지 마라"). 그 지시를 없애기만 하면
     * 모델은 습관대로 돌아가므로, 정반대 방향의 지시(복습표)와 총량 상한을 함께 넣었다.
     *
     * <p>여기서 지키는 것은 <b>상한이 존재한다는 사실</b>이다. 이 프롬프트의 요구가 전부
     * 하한("몇 개 이상")이었다는 것이 이번 사고의 구조적 원인이었고, 다음에 프롬프트를
     * 다듬다가 이 한 줄이 빠지면 같은 자리로 되돌아간다.
     */
    @Test
    @DisplayName("입문편에 새 용어 총량 상한이 있다 — 하한만 있는 프롬프트가 용어 폭증을 만들었다")
    void capsNewTermsInBeginnerEdition() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("숫자가 박힌 지시만 지켜진다 — 상한도 숫자여야 한다")
                .contains("[새 용어] — 한 글에 6개까지")
                .as("상한을 두 곳에 다르게 적으면 어느 쪽을 지킬지 모른다")
                .doesNotContain("16개")
                .as("상한이 '안 풀고 써도 된다'는 허가로 읽히면 정반대 결과가 된다")
                .contains("정의 없이 지나가는 용어는 0개다")
                .contains("허가가 아니다")
                .as("영어 약자를 원어로만 풀면 초보자에게는 푼 것이 아니다(TLB 사고)")
                .contains("<무엇의 약자인지 + 한국어 뜻>");
    }

    /**
     * 심화편이 <b>입문편을 되풀이하지 않게</b> 막는 장치 셋이 살아 있는지.
     *
     * <p>모델에게는 배경을 한 번 더 깔아 주는 쪽이 언제나 안전한 선택이라, 막지 않으면
     * 심화편의 앞 절반이 입문편 요약이 된다. 장치는 ① 되풀이를 몰아넣을 자리를 따로 주고
     * ({@code ## 이 글을 읽기 전에}), ② 입문편 절 이름을 금지하고, ③ 「언제 깨지는가」의
     * 순서를 지정하는 것이다. ③이 필요한 이유는 09-03 실물의 항목 11개 중 다섯이
     * 자바 개발자가 만날 일 없는 C 영역이었기 때문이다.
     */
    /**
     * <b>제목은 같고 slug만 다르다</b>는 규칙이 프롬프트와 짝짓기 규칙 양쪽에 살아 있는지(2026-09-03).
     *
     * <p>두 편은 제목이 똑같아야 한다 — 화면에서 편을 가르는 것은 제목이 아니라 배지이고,
     * 제목까지 다르면 목록에서 두 편이 남남으로 보인다. 반대로 slug 꼬리는
     * {@code DocumentEditions.ADVANCED_SUFFIX}와 <b>글자까지 같아야</b> 한다.
     * 갈라지면 두 편이 정상적으로 만들어지고 승인되는데 <b>서로를 못 찾는다</b> —
     * 배지도 링크도 안 나오고, 원인은 문자열 하나다. 예외도 로그도 없다.
     */
    @Test
    @DisplayName("제목은 같고 slug 꼬리는 짝짓기 규칙과 같은 값이다 — 갈라지면 두 편이 서로를 못 찾는다")
    void advancedKeepsTitleAndUsesPairingSuffix() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("제목까지 다르면 목록에서 두 편이 남남으로 보인다")
                .contains("입문편 제목을 글자 하나 다르지 않게 그대로 옮겨 적는다")
                .as("꼬리는 DocumentEditions.ADVANCED_SUFFIX와 한 값이어야 한다")
                .contains("\"" + DocumentEditions.ADVANCED_SUFFIX + "\"");

        // user 메시지도 같은 규칙을 실물로 한 번 더 박는다(값을 채우는 자리에 규칙을 붙인다).
        GeneratedDocumentItem beginner = new GeneratedDocumentItem(
                "부모 행을 지울 때 자식 행은 어떻게 되는가", "on-delete-actions",
                "# 제목\n\n## 무엇인가\n정의.", List.of("database"));

        assertThat(generator.buildAdvancedPrompt(TestDomains.DATABASE, beginner, List.of("database")))
                .contains("\"부모 행을 지울 때 자식 행은 어떻게 되는가\"")
                .contains("\"on-delete-actions" + DocumentEditions.ADVANCED_SUFFIX + "\"")
                .as("입문편 전문을 넘기는 것이 이 편의 존재 이유다")
                .contains("--- 입문편 시작 ---")
                .contains("## 무엇인가\n정의.");
    }

    @Test
    @DisplayName("심화편이 입문편을 되풀이하지 못하게 막는다 — 안 막으면 앞 절반이 요약이 된다")
    void advancedPromptAvoidsRepeatingBeginner() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("되풀이를 몰아넣을 자리를 줘야 나머지가 깨끗해진다")
                .contains("## 이 글을 읽기 전에")
                .contains("되풀이는 이 절에서 끝낸다")
                .as("입문편 절 이름을 쓰는 것 자체가 되풀이하고 있다는 신호다")
                .contains("전부 입문편이 쓰는 이름이다")
                .as("개수만 박으면 모델은 채우기 쉬운 교과서적 항목부터 채운다")
                .contains("실무에서 실제로 만나는 것을 앞에 놓는다")
                .as("넣을지 뺄지는 세 질문으로 가린다(2026-11-13, docs/WRITING_STYLE.md 9절)")
                .contains("입문편에서 배운 걸로 설명되나?")
                .contains("백엔드 개발자가 하는 일에 맞나?")
                .contains("이 글의 이야기인가?")
                .as("장면마다 첫 사례는 이야기로 쓴다(사용자가 고친 NAT 심화편)")
                .contains("장면마다 첫 항목은 이야기로 쓴다");
    }

    /**
     * <b>비유를 하나로 묶어 둔 규칙을 푼 것을 지킨다.</b> 전에는 "비유는 문서 전체에서
     * 왜 필요한가 절에서만"이었다. 그 결과 8/15 실물은 뒤쪽 다섯 절을 <b>"스냅샷"이라는 말
     * 하나로</b> 설명했고, 그 말을 모르면 절 다섯 개를 통째로 잃는 문서가 됐다.
     *
     * <p>비유 개수를 무제한으로 풀지 않은 이유는 [덜어낼 것]과 부딪히기 때문이다 —
     * 비유는 늘어나면 곧 부연이 된다. 그래서 <b>2개</b>라는 숫자를 박았다. 숫자가 박힌 지시만
     * 실제로 지켜졌다는 것이 이 프롬프트에서 두 번 확인된 사실이다(8/14 고급 재료, 8/18 해설 분량).
     */
    @Test
    @DisplayName("비유 하나를 세워 끝까지 끌고 간다 — 스냅샷 하나로 다섯 절을 설명했다")
    void allowsSecondAnalogyForInvisibleMechanics() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("2026-11-13 사용자가 고른 방식: 비유 개수 대신 하나를 끝까지 잇는다")
                .contains("하나를 세워 끝까지 끌고 간다")
                .doesNotContain("본문 문장에 쓰는 비유는 4개까지다")
                .as("한 낱말에 기댄 설명이 이번 사고의 다른 얼굴이다")
                .contains("그 절의 설명을 한 낱말에만 기대지 마라");
    }

    @Test
    @DisplayName("비유 문장은 비유임을 알리는 말로 시작한다 — 알림말 없는 비유를 실제 장면으로 읽었다")
    void analogySentenceStartsWithMarker() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("2026-11-19 TCP·HTTP 시험 교정 교열: \"수도관 앞에서는…\"이 실제 장면처럼 읽혔다")
                .contains("비유 문장은 비유임을 드러낸다")
                .as("알림말 고르기·횟수는 교정 교열이 맡는다. 생성은 \"되풀이 금지\", 교정 교열은 \"두 번까지\"로 어긋났었다(2026-11-26)")
                .contains("다음 단계의 교정 교열이 맡는다").doesNotContain("같은 알림말을 되풀이하지 마라");
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .contains("비유 문장은 비유임을 드러낸다")
                .contains("다음 단계의 교정 교열이 맡는다").doesNotContain("같은 알림말을 되풀이하지 마라");
    }

    @Test
    @DisplayName("빈말·예고 지우기는 교정 교열만 맡는다 — 두 프롬프트에 같은 규칙을 두지 않는다")
    void fillerAndPreviewBelongToPolish() {
        for (String prompt : new String[] {ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT, ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT}) {
            assertThat(prompt)
                    .contains("번역투·빈말·예고·문장 길이·줄바꿈 같은 문장 다듬기는 다음 단계의 교정 교열이 맡는다")
                    .doesNotContain("신기할 일도 아니다").doesNotContain("이제 ~를 살펴보자");
        }
    }

    /**
     * <b>새 절 둘에 완성 예시가 붙어 있는지.</b> 8/18 재생성분에서 {@code ## 언제 깨지는가}의
     * 항목 형식이 흔들렸다 — 전에는 {@code **1. 쓰기 스큐**}였는데 번호가 사라졌고, 검증기가
     * 항목 7개를 1개로 세어 헛경고를 냈다. 검증기 패턴도 고쳤지만 근본 원인은 <b>프롬프트가
     * 이 절의 형식을 한 번도 보여 준 적이 없다</b>는 것이다.
     *
     * <p>이 저장소는 예시가 규칙을 이긴다는 것을 반대 방향으로 이미 겪었다(8/15 하이픈 사고).
     * 그래서 지키는 것은 예시 문구가 아니라 <b>예시가 존재한다는 사실</b>과, 예시가 주제를
     * 베껴 가지 못하게 막는 한 줄이다. 뒤쪽이 빠지면 모든 문서의 깨지는 조건이 캐시 이야기가 된다.
     */
    @Test
    @DisplayName("새 절 둘에 완성 예시가 붙어 있다 — 형식을 말로만 적으면 매번 다른 모양으로 온다")
    void showsWorkedExamplesForNewSections() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("항목 제목 형식이 흔들려 검증기가 헛울린 자리")
                .contains("#### 캐시 스탬피드")
                .as("네 번째 줄(새 용어 정의)까지 예시가 보여 줘야 한다")
                .contains("- **뮤텍스(mutex)** —")
                .as("이게 빠지면 모든 문서의 깨지는 조건이 캐시 이야기가 된다")
                .contains("주제(캐시)는 가져다 쓰지 마라");

        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("칸 이름만 주면 '언제 쓰나' 칸이 흔들린다")
                .contains("| TTL(time to live) |")
                .contains("주제(캐시)는 가져다 쓰지 마라");
    }

    /**
     * <b>2026-08-14 개정의 핵심을 못 박는다.</b> 고급 재료가 사흘을 못 버텨 마지막 날 문제가
     * 3개(그중 1개는 껍데기)만 나온 사고가 있었다. 원인은 고급 재료 지시에 <b>개수가 없었던</b>
     * 것이다 — 실측에서 유일하게 숫자가 박혀 있던 "면접 질문 3~4개"만 그대로 지켜졌다.
     *
     * <p><b>2026-11-13에 개수를 일부러 뺐다.</b> 같은 외래키 주제를 API로 돌려 보니 "7가지 이상"을
     * 채우려고 인덱스·잠금 같은 뒤 글 주제를 끌어왔다. 문제 수는 맞추지 않아도 된다고 사용자가 정했고,
     * 재료가 모자란 날은 문제 생성이 못 채운 이유(skipReason)를 남긴다. 그래서 이제 지키는 것은
     * <b>절이 남아 있는가</b>와 <b>개수를 채우려고 범위를 넘지 말라는 지시</b>다.
     */
    @Test
    @DisplayName("고급 재료 절은 남기고, 개수를 채우려고 범위를 넘지 말라고 적는다")
    void pinsAdvancedMaterialQuota() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("고급 전용 절이 모델 재량이면 아예 없는 문서가 나온다")
                .contains("## 어떤 때 통하지 않는가")
                .as("하한이 범위를 넘게 만들었다")
                .doesNotContain("7가지 이상").doesNotContain("6개 이하면 실패다")
                .contains("모자라도 채우지 마라");
    }

    /**
     * <b>제목 규칙이 명사구로 뒤집힌 것을 못 박는다</b>(2026-09-17).
     *
     * <p>사용자가 Flyway 문서 제목을 「…무엇으로 아는가」에서 「데이터베이스 마이그레이션 도구의
     * 버전 관리 기법 (Flyway)」로 고친 것이 계기다. 옛 제목은 규칙 위반이 아니라 <b>규칙대로
     * 나온 것</b>이었다 — 프롬프트가 "이 글이 답하는 질문 하나에 대응해야 한다"고 시켰고
     * (O) 예시까지 의문문이었다.
     *
     * <p>지키는 것은 셋이다. ① 의문문 금지가 규칙 문장으로 있는가, ② <b>(O) 예시가 명사구인가</b>
     * (이 저장소는 예시가 규칙을 이긴다는 것을 세 번 확인했다 — 예시가 옛 형식으로 돌아가면
     * 규칙 문장은 힘을 잃는다), ③ 주제 문장의 말투를 제목으로 옮기지 말라는 한 줄이 있는가.
     * ③이 없으면 모델은 대기열의 말하듯 적힌 주제 문장을 <b>제목의 초안</b>으로 읽는다.
     */
    @Test
    @DisplayName("제목은 명사구로 시킨다 — 옛 규칙이 의문문을 시켰고 실물 제목이 전부 그렇게 나왔다")
    void pinsNounPhraseTitleRule() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("규칙 문장이 있어야 예시의 근거가 선다")
                .contains("제목은 이 글이 다루는 개념을 가리키는 <명사구>로 쓴다")
                .as("금지는 어미를 실물로 보여 줘야 지켜진다")
                .contains("의문형 어미로 끝내지 마라")
                .as("제품 이름을 뒤로 빼야 목록이 개념 순으로 읽힌다")
                .contains("일반 개념을 앞에 쓰고 제품 이름을 괄호에 넣는다")
                .as("괄호 규칙이 의무가 되면 제품 없는 주제에 억지 괄호가 붙는다")
                .contains("가리킬 제품이 없으면 괄호를 쓰지 마라")
                .as("이게 없으면 말하듯 적힌 주제 문장이 그대로 제목이 된다")
                .contains("그 말투를 제목으로 옮기지 마라");
    }

    /**
     * <b>프롬프트의 제목 예시가 검증기를 통과하는지</b>(2026-09-17).
     *
     * <p>{@link #lengthInstructionMatchesValidatorWarnLine}과 같은 종류의 짝이다. 프롬프트가
     * 모범이라고 보여 준 제목이 검증기에 걸리면 <b>지시를 잘 따른 문서일수록 경고를 달고</b>
     * 나오고, 상시로 뜨는 경고는 사람이 경고 전체를 안 보게 만든다. 반대로 금지 예시가
     * 검증기를 그냥 통과하면, 그 검사는 막으려던 것을 못 막는 검사다.
     *
     * <p>예시를 테스트에 다시 적지 않고 <b>프롬프트에서 뽑아 쓰는</b> 이유: 여기 적어 두면
     * 다음에 예시를 손볼 때 두 곳이 또 갈라진다. 갈라져도 예외가 나지 않는 종류다.
     */
    @Test
    @DisplayName("프롬프트의 (O) 제목은 검증기를 통과하고 (X)는 걸린다 — 어긋나면 잘 따른 문서가 경고를 단다")
    void titleExamplesAgreeWithValidator() {
        String block = titleRuleBlock(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT);

        assertThat(exampleTitles(block, "(O) "))
                .as("[제목] 절에 모범 예시가 있어야 한다")
                .isNotEmpty()
                .allSatisfy(title -> assertThat(titleStyleWarnings(title))
                        .as("모범으로 보여 준 제목 \"%s\"이 검증기에 걸리면 안 된다", title)
                        .isEmpty());

        assertThat(exampleTitles(block, "(X) "))
                .as("[제목] 절에 금지 예시가 있어야 한다")
                .isNotEmpty()
                .allSatisfy(title -> assertThat(titleStyleWarnings(title))
                        .as("금지로 보여 준 제목 \"%s\"을 검증기가 잡아야 한다", title)
                        .isNotEmpty());
    }

    /** 시스템 프롬프트에서 {@code [제목]} 절만 잘라 낸다 — (X)/(O) 예시는 다른 절에도 있다. */
    private static String titleRuleBlock(String prompt) {
        int start = prompt.indexOf("[제목]");
        int end = prompt.indexOf("[문서 구조]", start);
        assertThat(start).as("[제목] 절이 프롬프트에 있어야 한다").isNotNegative();
        assertThat(end).as("[제목] 절 다음에 [문서 구조]가 와야 한다").isGreaterThan(start);
        return prompt.substring(start, end);
    }

    private static List<String> exampleTitles(String block, String marker) {
        return block.lines()
                .map(String::strip)
                .filter(line -> line.startsWith(marker))
                .map(line -> line.substring(marker.length()).strip())
                .toList();
    }

    /**
     * 제목 형식 경고만 골라 낸다. 본문은 제목 한 줄짜리 껍데기라 절 누락·분량 같은 다른 지적이
     * 잔뜩 따라오는데, 이 테스트가 보려는 것은 <b>제목</b>에 대한 판정뿐이다.
     */
    private static List<String> titleStyleWarnings(String title) {
        return DocumentDraftValidator.validate(title, "example-slug", "# " + title + "\n\n본문.")
                .stream()
                .map(check -> check.message())
                .filter(message -> message.startsWith("제목이") || message.startsWith("제목에"))
                .toList();
    }

    /**
     * 정의를 맨 앞에 두라는 요구와 담백한 문체 규칙이 살아 있는지 본다.
     * 1차 실물은 캐시의 정의가 비유 세 문장 뒤에 나왔고, 그마저 "왜 필요한가" 안에 묻혀 있었다.
     */
    @Test
    @DisplayName("정의가 첫 절이고, 군더더기 금지 규칙이 실물 예시와 함께 실린다")
    void putsDefinitionFirstAndBansFiller() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("개념·용어 정의가 문서의 첫 절이어야 한다")
                .contains("## 무엇이고 왜 필요한가")
                .contains("첫 문장이 이 개념의 정의다")
                .as("추상적 금지보다 실물 예시가 훨씬 잘 지켜진다")
                .contains("[덜어낼 것]")
                .contains("한 문장을 지웠는데 뜻이 그대로면 그 문장은 군더더기다");
    }

    /**
     * 용어 목록을 <b>하이픈 목록</b>으로 요구하는지.
     *
     * <p>2026-08-15 실물에서 용어 5개가 화면에서 한 문단으로 뭉쳐 나왔다. 모델은 지시를 그대로
     * 지켰고, 틀린 것은 지시 쪽이었다 — 예시가 {@code **용어** — 정의.}였는데 마크다운의
     * 홑줄바꿈은 문단을 끊지 않는다. 정의를 찾기 쉽게 하려고 만든 절이 가장 읽기 힘든
     * 덩어리가 됐다.
     *
     * <p>이 테스트가 지키는 것은 하이픈 한 글자다. 사소해 보이지만 검증기가 잡을 수 없는
     * 종류의 결함이라(원문만 봐서는 멀쩡하다) 여기서 못 박지 않으면 다음에 프롬프트를
     * 손볼 때 조용히 사라진다.
     */
    @Test
    @DisplayName("핵심 용어는 하이픈 목록으로 요구한다 — 줄만 바꾸면 화면에서 한 문단으로 붙는다")
    void requiresBulletedTermList() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .contains("핵심 용어를 하이픈 목록으로 정의한다")
                .as("왜 하이픈이어야 하는지를 함께 적어야 모델이 규칙을 지킨다")
                .contains("줄만 바꾸면 마크다운이 한 문단으로 붙여 버린다")
                .as("SR #198 새 용어가 11개 쏟아져 입문 독자가 버거웠다 — 두 절 합쳐 6개, 표는 하나로 센다")
                .contains("[새 용어] — 한 글에 6개까지")
                .contains("구성 요소 표는 통째로 하나로 센다")
                .contains("앞 절과 합쳐 6개를 넘기지 마라")
                .doesNotContain("8~12행이 적당하다");
    }

    /**
     * "실무에서는 이렇게 쓴다" 절이 <b>쓰는 장면</b>을 요구하는 자리로 남아 있는지 본다.
     *
     * <p>이 절은 두 방향으로 변질된다. 하나는 <b>설정 이름·기본값 카탈로그</b> — 처음 이름이
     * "어디서 만나는가"였을 때 지시가 실제로 그렇게 흘렀다. 다른 하나는 <b>본론의 요약</b>이다.
     * 모델 입장에서는 둘 다 안전한 선택이라(원리를 한 번 더 쓰거나 목록을 늘어놓는 것이,
     * 구체적인 장면을 지어내는 것보다 틀릴 위험이 적다) 못 박아 두지 않으면 돌아간다.
     *
     * <p>카탈로그로 흐르는 것은 이제 [금지]의 "제품별 설정 기본값"이 막는다. 그 금지가
     * 이 절을 지키는 장치이기도 하다는 뜻이라, 여기서 함께 확인한다 — 한쪽만 남으면
     * 다시 설정값 목록으로 돌아간다.
     */
    @Test
    @DisplayName("'실무에서는 이렇게 쓴다'는 떠올릴 신호만 적는다 — 카탈로그나 본론 요약으로 변질되지 않게")
    void pinsHowItIsUsedInPracticeSection() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .contains("## 실무에서는 이렇게 쓴다")
                .as("SR #186 이야기 문단은 빼고 신호만 — 실무 장면은 심화편이 맡는다")
                .contains("첫 문단 1~2문장으로 그 신호만 적는다")
                .contains("이야기 문단은 쓰지 마라")
                .as("SR #194 노트북 장면 신호는 서버 코드와 닿지 않았다 — 예문도 같은 주제면 그대로 옮긴다")
                .contains("백엔드 개발자가 서버를 운영하며 보는 증상으로 쓴다")
                .doesNotContain("화면이 굳었는데")
                .as("SR #194 표는 문제 재료라 빠짐없이, 그림·설명은 본론이 쓰는 것만")
                .contains("표 밖의 설명 문단과 그림은 본론에서 다시 쓰는 구성 요소만 다룬다")
                .as("SR #196 예문이 운영체제면 같은 주제 글에 그대로 옮겨진다")
                .doesNotContain("상태 다섯 가운데")
                .as("SR #196 무대 규칙과 부딪치지 않게 예외로 적는다")
                .contains("「실무에서는 이렇게 쓴다」의 신호는 예외다")
                .as("방치하면 본론 요약이 된다")
                .contains("앞 절에 나온 원리·동작 순서·코드·그림을 다시 설명하지 마라")
                .as("설정값 목록으로 흐르는 것은 금지 항목이 막는다")
                .contains("제품별 설정 기본값");
    }

    /**
     * <b>ASCII 다이어그램을 걷어낸 결정을 못 박는다.</b> 이건 취향 문제가 아니라 측정된 결함이다 —
     * 8/15 실물의 격리 수준 표를 렌더링 상태에서 재 보니 헤더 줄의 칸 끝이 182px, 바로 아래
     * 데이터 줄의 같은 칸이 161px로 21px 어긋났다. 이 화면의 등폭 글꼴에서 한글 4글자와
     * 영문 8칸이 똑같이 56px이라, 모델이 한글 한 글자를 공백 2칸으로 환산해 가며 칸을 맞춰야
     * 하는데 그걸 매번 해낼 리가 없다.
     *
     * <p>이 테스트가 지키는 것은 <b>표현 수단의 분업</b>이다. "비교는 표로"가 빠지면 모델은
     * 곧바로 ASCII로 돌아간다(예시가 그쪽이 훨씬 많다). 증상은 조용하다 — 문서는 생성되고
     * 검증도 통과하며, 읽는 사람만 매번 불편하다.
     */
    @Test
    @DisplayName("비교는 표로, 순서는 번호 목록으로 — ASCII로 칸을 맞추면 한글 폭 때문에 어차피 어긋난다")
    void bansAsciiColumnAlignment() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .contains("비교·대조는 마크다운 표로 쓴다")
                .contains("ASCII로 칸을 맞추지 마라")
                .as("순서 있는 흐름의 대체 수단까지 줘야 ASCII로 돌아가지 않는다")
                .contains("순서가 있는 흐름은 번호 목록으로 쓴다")
                .as("굵은 글씨 한 줄은 마크다운에서 그냥 문단이라 위계를 못 만든다")
                .contains("### 왜 이렇게 설계됐는가");
    }

    /**
     * 2026-10-10까지 나온 문서 30편에 그림이 한 장도 없었다. "예외로 허용한다"는 말로는
     * 나오지 않았다 — 코드 예제 금지를 풀었을 때와 같다. 자리는 그대로 요구하되, 그림은 사람이
     * 그리므로 모델은 관리 콘솔이 찾을 수 있는 손그림 자리표만 남긴다.
     */
    @Test
    @DisplayName("두 편 모두 절마다 손그림 자리를 남기고, 뺄 때는 중복 기준을 따른다")
    void asksForDiagramPerSection() {
        for (String prompt : List.of(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt)
                    .contains("[그림] — 절마다 하나씩, 겹치지 않게")
                    .contains("본론의 ## 절마다 하나")
                    .as("빼는 자리는 정한 이유가 있을 때만 — 목록 옆이라고 다 빼면 그림이 다시 사라진다")
                    .contains("그림이 바로 옆 번호 목록의 단계를 상자로 한 줄 늘어놓은 것뿐이다")
                    .as("관리 콘솔의 손그림 대기는 mermaid 펜스 안의 표지만 찾는다")
                    .contains("손그림 자리는 ```mermaid 펜스 안에 쓴다")
                    .contains("너는 그림을 그리지 말고 손그림 자리만 남긴다")
                    .contains("A[\"손그림 자리: (그림 이름)\"]")
                    .as("그림이 그려지기 전에도 글만으로 읽혀야 한다")
                    .contains("그림에만 있는 사실을 두지 마라")
                    .doesNotContain("sequenceDiagram")
                    .contains("같은 종류를 연달아 쓰지 마라")
                    .as("ASCII 그림으로 돌아가면 한글 폭 때문에 다시 어긋난다")
                    .contains("ASCII 그림은 쓰지 마라")
                    .as("장면 자리는 관리 콘솔이 이 표지로 손그림 대기를 찾는다(FigureRequests.MARKER)")
                    .contains("%% 손그림:");
        }
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("꼬리표 목록 안에 그림이 끼면 형식이 깨진다")
                .contains("장면의 첫 이야기 항목 문단 뒤에 둔다");
    }

    @Test
    @DisplayName("손그림 자리는 대기 목록에 잡히고 그림 형식 경고를 내지 않는다(남은 요청의 승인 차단은 따로 뜬다, SR #206)")
    void figurePlaceholderPassesChecks() {
        String placeholder = """
                ```mermaid
                flowchart LR
                  %% 손그림: 장면. 두 스레드가 서로의 열쇠를 기다린다
                  A["손그림 자리: 서로를 기다리는 두 스레드"]
                ```
                """;
        String body = "# 제목\n\n## 바탕이 되는 개념\n\n설명.\n\n## 무엇이고 왜 필요한가\n\n설명.\n\n## 본론\n\n그림을 본다.\n\n"
                + placeholder + "\n## 다음 본론\n\n그림을 본다.\n\n" + placeholder.replace("두 스레드\"", "세 스레드\"");

        assertThat(FigureRequests.extract(body)).hasSize(2).allMatch(r -> r.startsWith("장면."));
        assertThat(DocumentDraftValidator.validate("제목", "title-slug", body))
                .map(Object::toString)
                .noneMatch(c -> c.contains("번째 그림") || c.contains("설명이 빈 손그림 요청")
                        || c.contains("펜스 밖에 손그림 요청") || c.contains("그림이 없"));
    }

    @Test
    @DisplayName("입문편 실무 절은 소제목 없이 신호만 쓰고 앞 절을 되짚지 않는다")
    void beginnerPracticeDoesNotRepeatEarlierSections() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .contains("이 절의 소제목은 맨 끝의 \"### 헷갈리기 쉬운 점\" 하나뿐이다")
                .contains("앞 절에 나온 원리·동작 순서·코드·그림을 다시 설명하지 마라")
                .contains("\"## 실무에서는 이렇게 쓴다\"에는 두지 않는다")
                .as("SR #186 바탕은 2단계까지")
                .contains("단계는 2개까지다")
                .doesNotContain("그래서 무엇이 달라지는가");
    }

    @Test
    @DisplayName("심화편은 사례 하나를 한 자리에서만 풀고, 다른 절에서 되풀이하지 않는다")
    void advancedTellsEachCaseOnce() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("본론이 장면을 미리 말하면 같은 사례가 두 번 나온다")
                .contains("장면을 미리 소개하거나 장면끼리 견주는 표를 넣지 마라")
                .as("실무는 중급 재료라 남기되 장면의 대처와 겹치지 않게 한다")
                .contains("여기에는 고르는 기준만, 장면에는 깨진 모습과 대처만 쓴다")
                .contains("장면을 \"첫째, 둘째\"로 미리 소개하지 마라")
                .contains("같은 판단을 묻는 질문을 둘 만들지 마라")
                .as("다음 글 추천 카드가 첫 항목을 쓰므로 목록은 없애지 않는다")
                .contains("결론 2~4개")
                .contains("대본 문장을 항목으로 쪼개 다시 적지 마라")
                .contains("사례 하나는 한 자리에서만 풀어 쓴다")
                .doesNotContain("\"첫째, ~해서 깨진다\"")
                .doesNotContain("두껍게 써라");
    }

    @Test
    @DisplayName("주제마다 정한 입문편 코드 예제 개수를 요청에 싣고, 정하지 않았으면 싣지 않는다(SR #407)")
    void appendsPerTopicCodeExampleLimit() {
        StringBuilder none = new StringBuilder();
        ClaudeDocumentGenerator.appendCodeExampleLimit(none, null);
        assertThat(none).isEmpty();

        StringBuilder three = new StringBuilder();
        ClaudeDocumentGenerator.appendCodeExampleLimit(three, 3);
        assertThat(three.toString()).contains("[코드 예제 개수]").contains("3개까지").contains("\"2개까지\" 대신");

        StringBuilder zero = new StringBuilder();
        ClaudeDocumentGenerator.appendCodeExampleLimit(zero, 0);
        assertThat(zero.toString()).contains("코드 예제를 넣지 마라");
    }

    @Test
    @DisplayName("입문편은 결론 칸마다 몫이 달라 같은 결론을 되풀이하지 않는다")
    void beginnerGivesEachConclusionSlotItsOwnJob() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("SR #397 스프링 MVC 입문편에서 같은 결론이 여섯 번 나왔다")
                .contains("문서 전체에서 1~2개다")
                .doesNotContain("문서 전체에서 2~4개다")
                .contains("상자에는 그 절에서 처음 나온 사실만 쓴다")
                .contains("상자 문장을 바로 앞 문단에 먼저 쓰지 마라")
                .contains("상자는 왜 틀렸는지 문장을 되풀이하지 말고")
                .as("다음 글 추천 카드가 첫 항목을 쓰므로 목록은 남기고 몫만 나눈다")
                .contains("목록에는 첫 문단에 없는 결론만 쓴다");
    }

    @Test
    @DisplayName("심화편도 결론 상자는 그 절의 새 사실만, 정리 목록은 대본에 없는 것만 쓴다")
    void advancedGivesEachConclusionSlotItsOwnJob() {
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("SR #399 입문편(SR #397)과 같은 규칙")
                .contains("문서 전체에서 1~2개다")
                .doesNotContain("문서 전체에서 2~4개다")
                .contains("상자에는 그 절에서 처음 나온 사실만 쓴다")
                .contains("상자 문장을 바로 앞 문단에 먼저 쓰지 마라")
                .contains("목록에는 대본에 없는 판단 기준만 쓴다. 첫 항목도 같다");
    }

    @Test
    @DisplayName("입문편은 무대 하나를 세워 절마다 잇고, 심화편은 그 무대를 이어받는다")
    void bothEditionsShareOneStage() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("무대는 한 곳에서 한 번만 세워야 절마다 다시 소개하지 않는다")
                .contains("[무대] — 실제 서비스 한 곳을 세워 절마다 이어 붙인다")
                .contains("무대는 「무엇이고 왜 필요한가」에서 한 번만 세운다")
                .contains("다른 서비스로 옮겨 새 예시를 세우지 마라");
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("심화편이 새 무대를 세우면 사례가 흩어진다")
                .contains("[무대] — 입문편의 무대를 이어받는다")
                .contains("새 무대를 세우지 마라")
                .as("노트북 무대를 이어받으라고만 하면 「글의 주제」의 서버 장면과 부딪친다")
                .contains("그 서버를 이 글의 무대로 삼아 끝까지 쓴다")
                .contains("목록 마지막 줄은 입문편이 세운 무대를 한 문장으로 짚는다")
                .contains("장면은 무대가 깨지는 서로 다른 순간으로 짓는다")
                .as("면접 질문이 무대에 묶이면 다른 서비스 질문에 못 쓴다")
                .contains("질문은 무대 없이도 성립하게 묻는다")
                .as("확인 방법을 절마다 다시 풀면 같은 문장이 네 번 나온다(2026-11-24 생성본)")
                .contains("처음 푼 절에서만 풀고, 장면·면접·정리에서는 이름만 부른다");
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT + ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("지시서 용어가 본문에 '무대는 …'으로 새어 나왔다(2026-11-24 생성본)")
                .contains("\"무대\"는 이 지시서에서만 쓰는 말이다. 본문에는 쓰지 말고");
    }

    @Test
    @DisplayName("메모의 '그림:' 칸은 입문편에 실리고, 지정한 그림은 손그림 자리로 남기라고 시킨다")
    void beginnerPromptHonorsRequestedDiagram() {
        TopicBrief brief = TopicBrief.parse("""
                핵심 개념: 서버
                설명할 것: 어디에 있나
                그림: 휴대폰·공유기·라우터·서버·DB 배치도
                """);

        String prompt = generator.buildPrompt(TestDomains.CLOUD_INFRA, "서버와 클라이언트", brief, List.of(), List.of());

        assertThat(prompt).contains("그림: 휴대폰·공유기·라우터·서버·DB 배치도");
        assertThat(prompt).contains("\"그림\"에 적힌 그림은 반드시 손그림 자리로 남긴다");
    }

    /**
     * <b>설계 근거가 통째로 사라지는 것을 막는다.</b> "### 왜 이렇게 설계됐는가"를 문서 전체
     * 1개로 제한한 것은 가독성 결정이다(8/15 실물은 세 섹션 모두에 달려 있어 의례가 됐다).
     * 그런데 그 블록은 {@code [난이도 재료]}가 정의한 <b>중급 재료 그 자체</b>이기도 하다 —
     * "다른 선택지가 있었는데 왜 이걸 골랐는지".
     *
     * <p>제목만 줄이고 근거까지 줄면 중급 문제 날에 재료가 마른다. 8/14에 고급 날이
     * 빈손으로 끝난 것과 똑같은 구조다. 그래서 "나머지는 본문 문장으로 녹여 쓰되 근거
     * 자체는 빼지 마라"를 함께 박아 두고, 그 문장이 사라지지 않는지 여기서 지킨다.
     */
    @Test
    @DisplayName("소제목은 1개로 줄이되 설계 근거는 남긴다 — 근거까지 줄면 중급 날에 재료가 마른다")
    void keepsDesignRationaleEvenWithOneHeading() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("소제목 반복은 의례가 된다 — 개수를 못 박는다")
                .contains("문서 전체에서 1개다")
                .as("제목을 줄인다고 근거까지 줄이면 중급 재료가 3분의 1이 된다")
                .contains("본문 문장으로 녹여 쓴다")
                .contains("근거 자체를 빼지 마라");
    }

    /**
     * "왜 필요한가"가 <b>곤란함 → 장점 → 단점</b> 세 박자를 요구하는지 본다.
     *
     * <p>전에는 "없으면 무엇이 곤란한지"만 요구해서 <b>문제 제기로만 끝났다</b>. 정작 이걸 왜
     * 쓰는지는 장점을 봐야 알 수 있는데 그 자리가 없었다.
     *
     * <p>단점을 함께 요구하는 것이 짝이다. 장점만 나열하면 광고문이 되고, 무엇보다 그 단점이
     * 곧 "## 언제 깨지는가"의 씨앗이다 — 두 절이 이어지지 않으면 문서가 앞뒤로 갈라진다.
     * 장점을 "숫자로 말할 수 있으면 숫자로"라고 못 박은 것은 [덜어낼 것]의 과장 금지와 같은
     * 규칙인데, 여기서 한 번 더 적는 이유는 장점 문단이 과장이 가장 나오기 쉬운 자리여서다.
     */
    @Test
    @DisplayName("'왜 필요한가'는 곤란함·장점·단점을 함께 요구한다 — 장점만 쓰면 광고문이 된다")
    void requiresBenefitAndCostInWhyItMatters() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("문제 제기로만 끝나면 왜 쓰는지가 빠진다")
                .contains("이어서 썼을 때의 장점을 쓴다")
                .as("장점은 과장이 가장 나오기 쉬운 자리다")
                .contains("숫자로 말할 수 있으면 숫자로")
                .as("단점은 '언제 깨지는가'의 씨앗이라 두 절을 잇는다")
                .contains("단점이 있으면 한 줄 붙인다");
    }

    /**
     * <b>주제·중복 회피 목록·태그는 시스템 프롬프트에 없어야 한다.</b> 그 셋은 요청마다 바뀌므로
     * {@link ClaudeDocumentGenerator#buildPrompt} 가 만드는 user 메시지의 몫이다.
     *
     * <p>왜 굳이 확인하는가: 프롬프트를 한 덩어리로 다시 쓰다 보면 {@code [주제] {개념명}} 같은
     * 자리표시자를 시스템 쪽에 넣기 쉽다. 그러면 <b>치환되지 않은 문자열이 매 요청에 그대로
     * 실려</b> 모델이 주제 지시를 두 번(하나는 빈 채로) 받는다. 게다가 시스템/유저를 나눈
     * 이유인 프롬프트 캐시가 흐려진다 — 시스템 쪽이 고정이어야 앞부분이 재사용된다.
     *
     * <p><b>2026-08-23에 검사를 좁혔다.</b> 전에는 중괄호가 <b>하나라도</b> 있으면 실패였다.
     * 같은 날 코드 예제를 허용하면서 그 규칙이 못 쓰게 됐다 — Java 예제를 프롬프트에 넣는 순간
     * 중괄호가 들어오는데, 그건 자리표시자가 아니라 코드다. 넓은 검사가 <b>정당한 변경을 막는</b>
     * 전형적인 경우라, 실제로 막고 싶은 것(한글이 든 중괄호 = 치환 안 된 자리표시자)만 남겼다.
     */
    @Test
    @DisplayName("요청마다 바뀌는 값은 시스템 프롬프트에 없다 — 주제·회피 목록은 user 메시지의 몫이다")
    void systemPromptHasNoPerRequestPlaceholders() {
        // 편이 둘로 늘면서 검사 대상도 둘이 됐다 — 새로 쓴 쪽이 더 위험하다.
        for (String prompt : List.of(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt)
                    .as("{개념명} 같은 치환 안 된 자리표시자가 그대로 실려 나가면 안 된다")
                    .doesNotMatch("(?s).*\\{[가-힣\\w]+}.*")
                    .as("주제는 user 메시지가 넣는다")
                    .doesNotContain("[주제]")
                    .doesNotContain("[이미 문서가 있는 주제]");
        }
        // 심화편은 입문편 <전문>을 user 메시지로 받는다. 시스템 쪽에 그 자리를 만들면
        // 요청마다 바뀌는 값이 고정 프롬프트에 섞여 프롬프트 캐시가 통째로 무의미해진다.
        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .as("입문편 본문은 user 메시지의 몫이다")
                .doesNotContain("--- 입문편 시작 ---");
    }

    /**
     * <b>2026-08-23 개정의 핵심을 못 박는다.</b> 사용자가 8/23 실물(「연결이 안 될 때 어느 계층에서
     * 끊겼는가」)을 읽고 "실무 상황만 있고 OSI 7계층 자체는 설명하지 않는다"고 지적했다.
     *
     * <p><b>원인은 바로 앞 8/19 개정이었다</b> — 주제를 좁히라고 시켰으니 "OSI 7계층"이 아니라
     * "증상으로 계층 가려내기"가 온 것이 맞다. 그래서 고친 방법은 <b>자리를 나누는 것</b>이다.
     * 좁은 주제는 그대로 두고, 상위 개념 전용 절을 문서 맨 앞에 따로 냈다.
     *
     * <p>이 테스트가 지키는 것은 문구가 아니라 <b>두 절의 분업</b>이다. "여기서 좁은 주제를
     * 정의하지 마라"가 빠지면 두 절이 같은 내용을 두 번 쓰고, "구성 요소를 전부 한 줄씩"이
     * 빠지면 일곱 층 중 서너 개만 적힌 표가 온다. 둘 다 조용하다 — 문서는 생성되고 검증도
     * 통과하며, 배경 지식이 없는 사람만 다시 첫 문단에서 막힌다.
     */
    @Test
    @DisplayName("상위 개념 전용 절이 맨 앞에 있다 — 주제를 좁히랬더니 기본 개념을 통째로 건너뛰었다")
    void putsFoundationSectionFirst() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_REQUIRED_SECTIONS)
                .as("이 절은 정의 절보다 앞에 온다 — 목록 순서가 곧 문서 순서다")
                .containsSubsequence("## 바탕이 되는 개념", "## 무엇이고 왜 필요한가");

        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("좁은 주제가 아니라 그 주제가 딛고 선 상위 개념을 다루는 자리다")
                .contains("주제와 먼 배경 지식에서 출발해, 주제 직전까지 순서대로 설명한다")
                .as("두 절이 겹치면 같은 말을 두 번 쓰게 된다")
                .contains("이 문서의 <좁은 주제>를 여기서 정의하지 마라")
                .as("일곱 층 중 서너 개만 적힌 표가 오는 것을 막는다 — 초급 재료가 그만큼 준다")
                .contains("일곱 개면 일곱 줄이다")
                .as("2026-11-13 분량 숫자를 뺐다 — 채우기 글을 불렀다. 대신 멈출 자리를 적는다")
                .contains("뒤에서 이름만으로 쓸 용어를 다 풀었으면 거기서 멈춘다")
                .doesNotContain("3,000~4,000자");
    }

    /**
     * <b>블로그에 그대로 올릴 수 있는 글로 만들기 위해 푼 두 가지를 지킨다.</b>
     * 목표 품질로 제시된 기술 블로그 글은 핵심 요약 불릿으로 시작해 Java 예제 일곱 개를 썼다.
     * 우리 문서에는 둘 다 없었는데, 요약은 자리가 없었고 코드는 프롬프트가 막고 있었다.
     *
     * <p><b>{@code ## 핵심 요약}은 [덜어낼 것]의 되풀이 금지와 정면으로 부딪친다.</b>
     * 요약은 정의상 되풀이다. 규칙끼리 부딪칠 때 어느 쪽이 이기는지 적어 두지 않으면 매번
     * 다른 쪽이 이긴다는 것을 8/23에 배웠으므로(좁은 주제 vs 기본 개념), 예외임을 명시했다.
     * 그 한 줄이 사라지면 모델은 담백 규칙을 따라 이 절을 한 줄로 줄인다.
     *
     * <p><b>코드는 개수로 풀었다.</b> 금지를 푸는 것만으로는 나오지 않는다 — 모델에게 코드를
     * 빼는 쪽이 언제나 안전하다(틀릴 위험이 없다). 백틱 규칙을 함께 지키는 이유는 실용적이다:
     * 본문에 {@code List<String>}을 맨몸으로 쓰면 검증기의 HTML 태그 검사가 <b>차단</b>으로
     * 잡아 그날 문서가 통째로 막힌다.
     */
    @Test
    @DisplayName("요약 절과 코드 예제가 프롬프트에 살아 있다 — 블로그 품질의 실제 격차는 이 둘이었다")
    void allowsSummaryAndCodeExamples() {
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .as("요약은 정의상 되풀이라, 예외라고 적지 않으면 담백 규칙에 밀려 사라진다")
                .contains("「정리」 첫 문단만 예외다")
                .as("2026-11-13 개수를 뺐다 — 개수를 채우려고 붙인 예제가 나왔다")
                .contains("[코드 예제]")
                .doesNotContain("예제를 3~5개 넣는다")
                .as("2026-12-16 입문편은 코드를 다루는 주제에만 — 운영체제 글에 time cat 출력이 끼었다")
                .contains("「글의 주제」가 코드·명령·설정을 직접 다룰 때만 예제를 넣는다")
                .contains("동작 원리를 설명하는 주제라면 예제를 넣지 마라")
                .as("SR #196 DB 글의 SQL 예제까지 빠지지 않게, '반드시 하나'가 금지와 부딪치지 않게")
                .contains("DB·자바·스프링 주제는 SQL이나 코드로 쓰는 개념이라 여기에 든다")
                .contains("예제를 넣는 글이라면 아래를 지킨다")
                .doesNotContain("예제가 반드시 하나 있어야 한다")
                .as("한 절에 몰아넣으면 개수만 채우고 주장은 못 보여 준다(09-03 실물이 그랬다)")
                .contains("예제는 서로 다른 절을 받쳐야 한다")
                .as("코드만 덩그러니 두면 개념 문서가 아니라 스니펫 모음이 된다")
                .contains("코드는 설명을 대신하지 못한다")
                .as("모델이 가장 자신 있게 틀리는 자리가 API 시그니처다")
                .contains("확신 없는 API 이름·시그니처는 쓰지 마라")
                .as("백틱을 안 감싸면 꺾쇠가 HTML 태그로 잡혀 승인이 차단된다")
                .contains("감싸지 않으면 꺾쇠가 HTML 태그로 보여 문서 승인이 막힌다");
    }

    /* ── 2026-09-16: 심화편 두 절의 이름을 바꿨다 ────────────────── */

    /**
     * <b>왜 바꿨나.</b> 제목만 보고 안에 무엇이 있는지 짐작할 수 없다는 지적이었다.
     * {@code ## 언제 깨지는가}는 무엇이 깨지는지(코드? 개념? 서버?)를 말하지 않는 데다
     * 내용은 시점이 아니라 <b>조건</b>이고, {@code ## 실제로는 어디에서 만나는가}는
     * "만난다"가 무엇을 뜻하는지 읽는 사람이 짐작해야 했다.
     *
     * <p><b>왜 이런 이름이 됐었나</b>가 원인 쪽에 더 가깝다. 뜻으로 가장 맞는 이름
     * ({@code ## 실무에서는 이렇게 쓴다})은 <b>입문편이 이미 쓰고 있었다</b>. 두 편의 절
     * 이름이 하나라도 겹치면 {@link ClaudeDocumentGenerator#editionOf}가 편을 가리지 못한다.
     * 그래서 뜻이 아니라 "안 겹치는 말"을 찾다가 어색한 이름이 됐다. 새 이름도 같은 제약을
     * 지킨다 — 아래 {@code editionOf} 테스트가 그것까지 함께 지킨다.
     */
    @Test
    @DisplayName("심화편 프롬프트가 새 절 이름을 쓴다 — 옛 이름은 새 문서에 나가지 않는다")
    void advancedPromptUsesRenamedSections() {
        String prompt = ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT;

        assertThat(prompt)
                .as("중급 재료 절")
                .contains("## 실무에서 어디에 나타나는가")
                .as("고급 재료 절")
                .contains("## 어떤 때 통하지 않는가");

        assertThat(prompt)
                .as("새로 나가는 문서에는 옛 이름이 한 번도 나오면 안 된다 — 두 이름이 섞이면 "
                        + "같은 자리를 두 이름으로 부르는 문서가 생기고 편 판정이 흔들린다")
                .doesNotContain("## 언제 깨지는가")
                .doesNotContain("## 실제로는 어디에서 만나는가");

        assertThat(ClaudeDocumentGenerator.ADVANCED_REQUIRED_SECTIONS)
                .as("검증기가 요구하는 절 이름도 프롬프트와 같아야 한다 — 갈라지면 매번 경고가 뜬다")
                .contains("## 실무에서 어디에 나타나는가", "## 어떤 때 통하지 않는가");
    }

    /* ── 2026-09-16: 글 전체가 하나로 읽히게 하는 규칙 둘 ────────── */

    /**
     * <b>절과 절 사이에 다리를 놓게 한다.</b>
     *
     * <p>사용자 지적은 둘이었다. "절과 절 사이가 툭툭 끊긴다"와 "글 전체가 무엇을 향해
     * 가는지 모르겠다". 원인 쪽이 중요하다 — 이 프롬프트는 흐름을 <b>일부러</b> 깎아 놨다.
     * {@code [덜어낼 것]}이 연결어("정리하면", "즉")를 이름으로 금지한다. 2026-08-15에
     * 분량 상한을 올리면서 넣은 규칙인데, 늘어난 지면이 부연으로 채워지는 것을 막으려고
     * "담백함"을 얻고 "이어짐"을 판 것이다.
     *
     * <p>그래서 "매끄럽게 써라"를 한 줄 더하는 것으로는 안 된다. 금지 목록과 정면으로
     * 부딪쳐 모델이 둘 중 하나를 조용히 무시하고, 어느 쪽을 무시했는지는 사람이 글을 다
     * 읽어야 안다. 대신 <b>자리</b>를 요구한다 — 각 절이 문장 하나로 시작하면 다리가
     * 들어설 칸이 생기고, 그 칸이 있는지는 검증기가 원문에서 셀 수 있다.
     *
     * <p>요약을 쓰라는 것이 아님을 함께 적는 것이 핵심이다. 그냥 "앞 절을 받아라"라고만
     * 하면 모델은 "앞에서 ~를 봤다. 이제 ~를 보자"를 쓰는데, 그건 {@code [덜어낼 것]}의
     * 예고·되풀이에 그대로 걸린다. 두 규칙이 서로를 무효로 만드는 자리라 못 박아 둔다.
     */
    @Test
    @DisplayName("절을 본론 문장으로 열라는 지시가 세 편에 모두 실린다 — 잇는 문장을 시켰더니 예고가 절마다 되풀이됐다(SR #253)")
    void promptsOpenSectionsWithTheMainPoint() {
        for (String prompt : List.of(ClaudeDocumentGenerator.CONCEPT_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT, ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt)
                    .as("자리를 요구하지 않으면 굵은 항목이 절 첫 줄부터 시작한다")
                    .contains("[절을 여는 문장]")
                    .contains("본론을 말하는 문장으로 시작한다")
                    .contains("앞 절을 요약하거나, 다음에 할 일을 예고하거나, 물음을 던지며 열지 마라")
                    .as("그림마다 안내 문장이 붙어 같은 말이 되풀이됐다(SR #253)")
                    .contains("그림 앞뒤에 안내 문장을 붙이지 마라")
                    .doesNotContain("바로 뒤에 어디를 봐야 하는지 한 줄");
        }
    }

    /**
     * 검증기의 문턱과 <b>프롬프트가 요구하는 숫자</b>가 같은지(2026-09-16 신설).
     *
     * <h2>왜 이 묶음이 필요한가</h2>
     *
     * <p>같은 규칙이 두 곳에 따로 적혀 있다. 프롬프트 본문에는 "7가지 이상"이 <b>글자로</b>
     * 있고, 검증기에는 {@code DocumentDraftValidator.MIN_FAILURE_MODES}가 있다. 둘을 잇는
     * 것은 주석 한 줄뿐이었다("프롬프트의 숫자와 같아야 한다").
     *
     * <p>커밋 169개를 훑어 같이 바뀐 짝을 세어 보고 정했다. {@link ClaudeDocumentGenerator}와
     * {@code DocumentDraftValidator}가 <b>14번 같이 바뀌었고, 그것이 검증기 변경의 64%</b>다.
     * 두 파일이 사실상 한 덩어리인데 연결이 사람의 기억에 맡겨져 있었다.
     *
     * <p><b>갈라지면 두 방향으로 다 나쁘다.</b> 검사가 느슨하면 지시를 어겨도 조용하고,
     * 검사가 빡빡하면 지시대로 쓴 문서가 매번 경고를 단다. 뒤쪽이 더 고약하다 — 경고가
     * 일상이 되면 사람이 경고를 안 보게 되고, 그때부터 검증기는 없는 것과 같다.
     *
     * <h2>왜 상수를 프롬프트에 끼워 넣지 않았나</h2>
     *
     * <p>{@code .formatted(MIN_FAILURE_MODES)}로 조립하면 어긋남이 구조적으로 불가능해진다.
     * 그래도 이 방법을 고른 것은 <b>프롬프트가 이 프로젝트에서 사람이 가장 자주 손으로 고치는
     * 글</b>이기 때문이다. 본문에 {@code %d}가 섞이면 읽기가 나빠지고, 읽기 나쁜 프롬프트는
     * 고쳐지지 않는다. 대신 어긋남을 빌드에서 잡는다.
     *
     * <p>문제 쪽은 이미 이렇게 하고 있다({@code ClaudeProblemGeneratorPromptTest}가 상수
     * 여덟 개를 대조한다). 문서 쪽만 분량 둘을 빼고 비어 있었다.
     */
    @Test
    @DisplayName("검증기 문턱이 프롬프트가 요구하는 숫자와 같다 — 갈라지면 잘 쓴 문서에 경고가 뜬다")
    void thresholdsMatchTheValidator() {
        String beginner = ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT;
        String advanced = ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT;

        assertThat(advanced)
                .as("2026-11-13 하한을 뺐다 — 개수를 채우려다 뒤 글 주제를 끌어왔다")
                .doesNotContain("6개 이하면 실패다").contains("모자라도 채우지 마라");
        // 코드 예제·본론 절 개수는 2026-11-13에 검사에서 뺐다. 지금 문서 78편에서 한 번도 안 울렸다
        assertThat(beginner).isNotBlank();
    }

    /**
     * <b>답변용 문체 규칙을 문서 프롬프트에도 건다</b>(2026-09-16).
     *
     * <p>규칙이 두 곳에 따로 있었다. 사용자의 CLAUDE.md는 <b>대화 답변</b>의 문체를 정하고,
     * 이 프롬프트는 자기 {@code [덜어낼 것]}을 따로 썼다. 그래서 답변에서는 금지된 것이
     * 문서에는 그대로 나왔다 — 실측하니 {@code ~하는 것} 21건, {@code ~할 수 있다} 16건,
     * {@code ~에 대해} 13건, {@code 것이다} 10건이었다.
     *
     * <p>반대로 <b>이미 두 곳 모두에 있던 규칙</b>은 잘 듣고 있었다. 이중 피동·{@code ~에 의해}·
     * {@code ~을 통해}·{@code 가지다}는 3,678문장에서 0~1건이다. 규칙을 한 곳에 모으는 것이
     * 문구를 더 세게 쓰는 것보다 잘 듣는다는 증거라, 없는 쪽에 마저 적는다.
     *
     * <p>줄표 규칙만 새로 정했다. 문장 <b>가운데</b>를 줄표로 끊고 정의를 끼워 넣는 자리가
     * 문장을 가장 길게 만든다(146자·137자 실물). 줄표 자체를 금지하지 않은 이유는 그것이
     * 이 문서들의 글맛이기 때문이다 — 자리만 문장 끝으로 옮긴다.
     */
    /** 2026-11-18부터 이 규칙은 교정 교열 단계가 맡는다. 생성 쪽에 다시 넣으면 규칙이 두 곳으로 갈린다. */
    @Test
    @DisplayName("답변용 문체 규칙이 교정 교열 프롬프트에 실리고 생성 프롬프트에서는 빠진다")
    void answerStyleRulesLiveInThePolishPrompt() {
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT)
                .as("번역투 — 문서에 13건 나왔다")
                .contains("\"~에 대해\"")
                .as("형식명사 — 문서에 31건 나왔다(~하는 것 21, 것이다 10)")
                .contains("\"~하는 것이다\"")
                .as("가능 표현 남발 — 문서에 16건 나왔다")
                .contains("\"~할 수 있다\" 남발")
                .as("줄표는 문장 끝에서만 — 문장 가운데를 끊는 정의가 문장을 가장 길게 만든다")
                .contains("줄표로 문장 가운데를 끊지 않는다");
        for (String prompt : List.of(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt).doesNotContain("\"~에 대해\"").doesNotContain("\"~할 수 있다\" 남발");
        }
    }

    /**
     * <b>문장 길이에 상한을 준다</b>(2026-09-16).
     *
     * <p>나간 문서 22편의 문장 3,678개를 재서 정했다. 중앙값은 42자로 멀쩡한데 <b>8%(299개)가
     * 80자를 넘고 최장이 149자</b>였다. 원인은 프롬프트에 있었다 — {@code [문체]}에 "한 문단은
     * 3문장"만 있고 <b>문장 길이 규칙이 아예 없다</b>. 100자짜리 세 문장으로 된 문단이
     * 규칙상 합격이었던 셈이다.
     *
     * <p>긴 문장의 정체도 셌다. 대부분 <b>둘을 한 문장에서 가른 것</b>이다(149자 실물:
     * "오버로딩은 …이고, 오버라이딩은 …이다"). 그래서 상한만 걸지 않고 <b>갈 곳</b>을 함께
     * 준다 — 둘을 가르는 문장은 표로 옮기라고. 이 저장소가 여러 번 확인한 것이,
     * 금지만 하면 모델이 다른 곳으로 새고 갈 곳을 주면 지킨다는 것이다.
     */
    /** 문장을 끊는 일은 교정 교열이, 표로 옮기는 일은 생성이 한다. 표는 구조라 교정 교열이 만들 수 없다(보존 대조). */
    @Test
    @DisplayName("문장 60자 상한은 교정 교열 프롬프트에, '둘을 가르면 표로'는 두 생성 프롬프트에 실린다")
    void sentenceCapInPolishTableRuleInGeneration() {
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT)
                .as("상한이 없으면 100자짜리 세 문장도 '한 문단 3문장' 규칙을 통과한다")
                .contains("한 문장은 공백을 넣어 60자 안팎으로 쓴다");
        for (String prompt : List.of(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt)
                    .as("상한만 걸고 갈 곳을 안 주면 모델은 쉼표로 이어 붙여 상한을 피한다")
                    .contains("둘 이상을 가르는 문장은 표로 옮겨라")
                    .doesNotContain("한 문장은 공백을 넣어 60자 안팎으로 쓴다");
        }
    }

    /**
     * <b>맨 앞 「글의 주제」에서 던진 질문을 끝에서 회수하게 한다.</b>
     *
     * <p>"글의 목적지가 안 보인다"를 막는 장치다. 전에는 본문 중간의 {@code > 이 글이 답하는 질문:}
     * 한 줄이 그 질문이었는데, 2026-11-08에 제목 바로 아래 「글의 주제」 상자로 옮겼다.
     * 질문이 앞으로 갔어도 마지막 절이 그것을 받지 않으면, 끝까지 읽어도 "이 글이 답한 게
     * 뭐였지"가 남는다.
     */
    @Test
    @DisplayName("글의 주제 상자를 제목 아래에 두고, 마지막 절이 그 질문에 답하게 한다")
    void bothPromptsOpenWithTopicAndCloseIt() {
        String beginner = ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT;
        String advanced = ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT;

        assertThat(beginner.indexOf("> **글의 주제**"))
                .as("입문편: 제목 아래, 바탕이 되는 개념보다 먼저")
                .isPositive()
                .isLessThan(beginner.indexOf("\n## 바탕이 되는 개념"));
        assertThat(advanced.indexOf("> **글의 주제**"))
                .as("심화편: 제목 아래, 이 글을 읽기 전에보다 먼저")
                .isPositive()
                .isLessThan(advanced.indexOf("\n## 이 글을 읽기 전에"));

        assertThat(beginner)
                .as("글의 주제는 사람이 쓰므로 모델은 옮겨 적기만 한다")
                .contains("[글의 주제 — 사람이 쓴 글]을 그대로 옮긴다")
                .doesNotContain("독자가 매일 겪는 장면 하나로 시작해")
                .as("사람이 쓴 글은 코드가 다시 끼우므로 모델에게 고치라고 하지 않는다")
                .doesNotContain("상자와 이 문장 중 하나가 틀린 것이니 고쳐라")
                .as("옛 질문 줄을 다시 시키면 질문이 두 군데가 된다")
                .doesNotContain("> 이 글이 답하는 질문:")
                .contains("\n## 정리\n")
                .contains("「글의 주제」가 던진 궁금증에 그대로 답이 되어야 한다");

        assertThat(advanced)
                .contains("[글의 주제 — 사람이 쓴 글]을 그대로 옮긴다")
                .as("글의 주제에 나온 새 이름은 본문에서 푼다 — 11-23 독자 점검이 'DB 연결' 미정의를 짚었다")
                .contains("본문에서 그 이름이 처음 나오는 자리에서 무엇을 가리키는지 푼다")
                .as("장면 수는 사람이 쓴 글이 정한다")
                .contains("장면은 「글의 주제」가 약속한 만큼만 쓰고")
                .doesNotContain("장면은 2~3개로 나누고")
                .doesNotContain("상자와 이 대본 중 하나가 틀린 것이니 고쳐라")
                .doesNotContain("> 이 글이 답하는 질문:")
                .contains("\n## 심화편 정리\n")
                .contains("「글의 주제」가 던진 질문에 그대로 답이 되어야 한다");
    }

    /**
     * <b>화면에서 읽히는 모양을 프롬프트가 정하는지</b>(2026-11-08).
     *
     * <p>굵은 글씨 한 줄 아래에 본문을 붙여 쓰면 화면에서 한 문단으로 뭉친다(marked의 홑줄바꿈).
     * 1102 두 편에서 오해·실무·실패 조건·면접 항목이 모두 그렇게 뭉쳐 있었다. 항목은 소제목으로,
     * 실패 조건은 꼬리표 목록으로, 오해는 줄 그은 제목과 상자로 바꾸면서 그 형식을 여기서 지킨다.
     */
    /**
     * <b>참고 자료 절을 시키되, 지어낸 주소를 막는 말을 함께 둔다</b>(2026-11-10).
     *
     * <p>배치 모델은 인터넷을 볼 수 없다. "참고 자료를 달아라"만 적으면 그럴듯한 블로그 주소를
     * 지어낸다. 그래서 표준·공식 문서로 좁히는 문장과, 확실하지 않으면 줄이라는 문장을 함께 지킨다.
     */
    @Test
    @DisplayName("두 편 모두 맨 끝에 참고 자료를 달고, 확실히 아는 공식 문서만 쓰게 한다")
    void bothPromptsAskForTrustedReferences() {
        for (String prompt : List.of(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT,
                ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)) {
            assertThat(prompt)
                    .contains("\n## 참고 자료\n")
                    .contains("<확실히 아는 주소만> 쓴다")
                    .contains("https://www.rfc-editor.org/rfc/rfc번호")
                    .contains("확실하지 않으면 개수를 줄여라");
        }
    }

    @Test
    @DisplayName("항목은 소제목·꼬리표·상자로 쓴다 — 굵은 줄 아래 붙여 쓰면 화면에서 한 문단으로 뭉친다")
    void bothPromptsFixHowItemsRender() {
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT)
                .as("줄바꿈 다듬기는 교정 교열이 맡는다(2026-11-18)")
                .contains("굵은 글씨 한 줄 바로 아래에 본문을 붙여 쓰지 않는다")
                .contains("한 문단에는 이야기 하나만 담고");
        assertThat(ClaudeDocumentGenerator.BEGINNER_SYSTEM_PROMPT)
                .contains("[강조와 줄바꿈]")
                .as("항목 이름을 소제목으로 다는 일은 구조라 생성에 남는다")
                .contains("항목에 이름을 붙일 때는 소제목")
                .as("입문편 오해 항목")
                .contains("### ~~\"(믿기 쉬운 문장)\"~~")
                .contains("> **(맞는 사실 한 문장)**");

        assertThat(ClaudeDocumentGenerator.ADVANCED_SYSTEM_PROMPT)
                .contains("[강조와 줄바꿈]")
                .contains("항목에 이름을 붙일 때는")
                .as("실패 조건 항목은 #### 제목 아래 꼬리표 목록이다 — 검증기가 #### 제목으로 센다")
                .contains("#### (항목 이름)")
                .contains("- `증상`").contains("- `원인`").contains("- `대처`")
                .as("실무 항목과 면접 질문도 소제목이다")
                .contains("### (항목 이름)")
                .contains("### Q. (질문)")
                .as("주제를 벗어난 실패 조건이 글을 흐린다(1102 심화편)")
                .contains("<「글의 주제」 안에서 깨지는 것만 고른다.>");
    }

    /**
     * <b>편 판정은 두 이름을 다 받는다.</b> 이름을 바꾼 날 이미 나가 있던 심화편이 14편이다.
     * 새 이름만 보면 그 14편이 전부 입문편으로 판정되고, 고급·중급이 근거 없는 폴백으로
     * 떨어진다. 실패가 아니라 조용한 품질 저하라 사람이 읽어야만 알아차린다.
     *
     * <p>옛 이름을 언제 지울지는 정하지 않았다 — 문서 14편이 살아 있는 한 그날이 오지 않는다.
     */
    @Test
    @DisplayName("옛 이름 문서도 심화편으로 판정된다 — 이미 나간 14편이 이 이름이다")
    void editionOfAcceptsBothSectionNames() {
        assertThat(ClaudeDocumentGenerator.editionOf("# 제목\n## 어떤 때 통하지 않는가\n"))
                .as("새 이름")
                .isEqualTo(DocumentEdition.ADVANCED);

        assertThat(ClaudeDocumentGenerator.editionOf("# 제목\n## 언제 깨지는가\n"))
                .as("옛 이름 — 이걸 놓치면 나가 있는 문서 14편이 전부 입문편이 된다")
                .isEqualTo(DocumentEdition.ADVANCED);

        assertThat(ClaudeDocumentGenerator.editionOf(
                "# 제목\n## 무엇인가\n## 실무에서는 이렇게 쓴다\n"))
                .as("입문편 절만 있으면 입문편이다 — 새 이름이 편 경계를 흐리면 안 된다")
                .isEqualTo(DocumentEdition.BEGINNER);
    }
}
