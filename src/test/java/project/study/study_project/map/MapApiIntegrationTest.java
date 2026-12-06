package project.study.study_project.map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.dto.AdminDomainSettingRequest;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.service.DomainSettingService;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 지도 API를 HTTP로 — 공개 여부, 진도, 점 이름, 숨김·꺼진 분야·코드 주제 제외, 순서. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class MapApiIntegrationTest {

    private static final String ADVANCED_BODY = "본문\n\n## 어떤 때 통하지 않는가\n\n내용";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private ProblemRepository problemRepository;
    @Autowired
    private QuizService quizService;
    @Autowired
    private DomainSettingService domainSettingService;
    @Autowired
    private DomainCatalog domainCatalog;

    @Test
    @DisplayName("비로그인도 주제와 문제 수를 보고, 진도는 0이다")
    void anonymousSeesTopicsWithZeroProgress() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document d = doc(t, "입문 글", "본문");
        problem(d.getSlug());
        problem(d.getSlug());

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(node(t, "attempted"), hasItem(0)))
                .andExpect(jsonPath(node(t, "solved"), hasItem(0)))
                .andExpect(jsonPath(node(t, "documents[0].slug"), hasItem(d.getSlug())))
                .andExpect(jsonPath(node(t, "documents[0].edition"), hasItem("BEGINNER")));
    }

    @Test
    @DisplayName("로그인하면 내 진도가 실린다")
    void loggedInSeesOwnProgress() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document d = doc(t, "입문 글", "본문");
        Problem p = problem(d.getSlug());
        problem(d.getSlug());
        User me = fixtures.user(Role.USER);
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "O"));

        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(node(t, "attempted"), hasItem(1)))
                .andExpect(jsonPath(node(t, "solved"), hasItem(1)));
    }

    @Test
    @DisplayName("문서가 없는 주제도 나오고, 제목은 줄인 주제 문장이다")
    void topicWithoutDocumentsHasEmptyDocuments() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 흐름 제어 — 윈도우로 속도를 맞추는 방식", 1000);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(0)))
                .andExpect(jsonPath(node(t, "title"), hasItem("TCP 흐름 제어")));
    }

    @Test
    @DisplayName("공백 없는 줄표로도 점 이름을 자른다")
    void shortenCutsAtDashWithoutSpaces() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 흐름 제어—윈도우로 속도를 맞추는 방식", 1000);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "title"), hasItem("TCP 흐름 제어")));
    }

    @Test
    @DisplayName("구분자가 없어도 24자를 넘으면 24자와 줄임표로 줄인다")
    void shortenTruncatesLongTitle() throws Exception {
        String longText = "가".repeat(30);
        TopicQueueItem t = topic(TestDomains.NETWORK, longText, 1000);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "title"), hasItem("가".repeat(24) + "…")));
    }

    @Test
    @DisplayName("점 이름은 입문편 제목이다. 심화편이 먼저 이어져 있어도 그렇다")
    void titleUsesBeginnerDocumentTitle() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        doc(t, "심화 글", ADVANCED_BODY);
        doc(t, "입문 글", "본문");

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "title"), hasItem("입문 글")))
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(2)))
                .andExpect(jsonPath(node(t, "documents[0].edition"), hasItem("ADVANCED")));
    }

    @Test
    @DisplayName("개념편은 CONCEPT 편으로 실리고, 입문편·심화편처럼 문제 수와 불 켜기에 든다")
    void conceptEditionCountsLikeOthers() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document beginner = doc(t, "입문 글", "본문");
        Document concept = Document.create(t.getDomain(), "입문 글", beginner.getSlug() + "-concept", "## 개념 정의\n\n내용",
                null, Set.of());
        concept.linkTopic(t.getId());
        documentRepository.saveAndFlush(concept);
        problem(beginner.getSlug());
        Problem conceptProblem = problem(concept.getSlug());
        User me = fixtures.user(Role.USER);
        quizService.submit(me.getId(), new QuizSubmitRequest(conceptProblem.getId(), "O"));

        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(2)))
                .andExpect(jsonPath(node(t, "documents[1].edition"), hasItem("CONCEPT")))
                .andExpect(jsonPath(node(t, "documents[1].slug"), hasItem(concept.getSlug())))
                .andExpect(jsonPath(node(t, "documents[1].problemTotal"), hasItem(1)))
                .andExpect(jsonPath(node(t, "documents[1].solved"), hasItem(1)))
                .andExpect(jsonPath(node(t, "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(node(t, "light"), hasItem("HALF")));
    }

    @Test
    @DisplayName("개념편만 있는 주제도 역이 열린다")
    void conceptAloneOpensStation() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document concept = Document.create(t.getDomain(), "개념 글", "solo-concept", "## 개념 정의\n\n내용", null, Set.of());
        concept.linkTopic(t.getId());
        documentRepository.saveAndFlush(concept);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(1)))
                .andExpect(jsonPath(node(t, "documents[0].edition"), hasItem("CONCEPT")))
                .andExpect(jsonPath(node(t, "title"), hasItem("개념 글")));
    }

    @Test
    @DisplayName("옛 절 이름이 든 글도 심화편이고, 편 판정이 배치와 같다")
    void editionMatchesGenerator() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        List<String> bodies = List.of("본문", ADVANCED_BODY, "본문\n\n## 언제 깨지는가\n\n내용", "## 어떤 때 쓰는가");
        for (String body : bodies) {
            doc(t, "글", body);
        }

        String json = mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(json,
                "$.data.domains[*].topics[?(@.id==" + t.getId() + ")].documents[*].edition"))
                .containsExactlyElementsOf(bodies.stream().map(b -> ClaudeDocumentGenerator.editionOf(b).name()).toList())
                .containsExactly("BEGINNER", "ADVANCED", "ADVANCED", "BEGINNER");
    }

    @Test
    @DisplayName("문서가 여럿이면 문제 수를 모두 더한다")
    void topicWithManyDocumentsSumsProgress() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        for (int i = 0; i < 3; i++) {
            problem(doc(t, "글 " + i, "본문").getSlug());
        }

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(3)))
                .andExpect(jsonPath(node(t, "problemTotal"), hasItem(3)));
    }

    @Test
    @DisplayName("숨긴 문서는 문서 목록과 문제 수에서 빠진다")
    void hiddenDocumentsAreLeftOut() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document shown = doc(t, "보이는 글", "본문");
        Document hidden = doc(t, "숨긴 글", ADVANCED_BODY);
        problem(shown.getSlug());
        problem(hidden.getSlug());
        hidden.hide();
        documentRepository.saveAndFlush(hidden);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents.length()"), hasItem(1)))
                .andExpect(jsonPath(node(t, "documents[0].slug"), hasItem(shown.getSlug())))
                .andExpect(jsonPath(node(t, "problemTotal"), hasItem(1)));
    }

    @Test
    @DisplayName("꺼진 분야의 주제는 지도에 없다")
    void disabledDomainIsLeftOut() throws Exception {
        TopicQueueItem on = topic(TestDomains.NETWORK, "켜진 분야 주제", 1000);
        TopicQueueItem off = topic(TestDomains.OS, "꺼진 분야 주제", 1001);
        domainSettingService.findAll().stream()
                .filter(s -> s.getDomain().equals(TestDomains.OS))
                .forEach(s -> domainSettingService.edit(TestDomains.OS,
                        new AdminDomainSettingRequest(false, s.getDisplayName(), s.getHint())));

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(on, "id"), hasItem(on.getId().intValue())))
                .andExpect(jsonPath("$.data.domains[?(@.code=='OS')]").isEmpty())
                .andExpect(jsonPath(node(off, "id")).isEmpty());
    }

    @Test
    @DisplayName("코드 주제는 분야 노선에 없고 자바 코드 노선에만 선다")
    void codeTopicsStandOnlyOnCodeLine() throws Exception {
        TopicQueueItem code = topicRepository.save(
                TopicQueueItem.fresh(TopicKind.CODE, TestDomains.NETWORK, "코드 주제", null, 1000));

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.domains[?(@.kind=='CONCEPT')].topics[?(@.id==" + code.getId() + ")]").isEmpty())
                .andExpect(jsonPath("$.data.domains[?(@.kind=='CODE')].topics[?(@.id==" + code.getId() + ")].id",
                        org.hamcrest.Matchers.hasItem(code.getId().intValue())));
    }

    @Test
    @DisplayName("분야는 등록부 순서, 주제는 sort_order 순서다")
    void ordersFollowRegistryAndSortOrder() throws Exception {
        List<DomainCode> registry = domainCatalog.enabled();
        DomainCode first = registry.get(0);
        DomainCode last = registry.get(registry.size() - 1);
        // 일부러 등록부 반대 순서로 저장하고, 같은 분야 안에서도 순번을 거꾸로 준다
        TopicQueueItem lastB = topic(last, "뒤 분야 둘째", 1003);
        TopicQueueItem lastA = topic(last, "뒤 분야 첫째", 1002);
        TopicQueueItem firstB = topic(first, "앞 분야 둘째", 1001);
        TopicQueueItem firstA = topic(first, "앞 분야 첫째", 1000);

        String body = mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> codes = JsonPath.read(body, "$.data.domains[*].code");
        assertThat(codes.indexOf(first.value())).isLessThan(codes.indexOf(last.value()));
        List<Integer> ids = JsonPath.read(body, "$.data.domains[*].topics[*].id");
        assertThat(ids.indexOf(firstA.getId().intValue())).isLessThan(ids.indexOf(firstB.getId().intValue()));
        assertThat(ids.indexOf(lastA.getId().intValue())).isLessThan(ids.indexOf(lastB.getId().intValue()));
        assertThat(ids.indexOf(firstB.getId().intValue())).isLessThan(ids.indexOf(lastA.getId().intValue()));
    }

    @Test
    @DisplayName("주제 없는 문서는 노선 끝에 역으로 선다. 입문편과 심화편은 한 역이다")
    void looseDocumentsBecomeStations() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document beginner = looseDoc(TestDomains.NETWORK, "직접 쓴 글 (TIME_WAIT)", "loose-x", "본문");
        Document advanced = looseDoc(TestDomains.NETWORK, "직접 쓴 글 (TIME_WAIT)", "loose-x-advanced", ADVANCED_BODY);
        problem(beginner.getSlug());
        problem(advanced.getSlug());

        String body = mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(-beginner.getId(), "shortName"), hasItem("TIME_WAIT")))
                .andExpect(jsonPath(node(-beginner.getId(), "documents.length()"), hasItem(2)))
                .andExpect(jsonPath(node(-beginner.getId(), "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(node(-advanced.getId(), "id")).isEmpty())
                .andReturn().getResponse().getContentAsString();

        List<Integer> ids = JsonPath.read(body, "$.data.domains[?(@.code=='NETWORK')].topics[*].id");
        assertThat(ids.indexOf(-beginner.getId().intValue())).isGreaterThan(ids.indexOf(t.getId().intValue()));
    }

    @Test
    @DisplayName("주제에 이으면 따로 서지 않고, 숨기거나 분야가 꺼지면 빠진다")
    void looseStationDisappears() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "TCP 연결", 1000);
        Document linked = looseDoc(TestDomains.NETWORK, "이을 글", "loose-a", "본문");
        linked.linkTopic(t.getId());
        Document hidden = looseDoc(TestDomains.NETWORK, "숨길 글", "loose-b", "본문");
        hidden.hide();
        Document off = looseDoc(TestDomains.OS, "꺼질 분야 글", "loose-c", "본문");
        documentRepository.flush();
        domainSettingService.findAll().stream().filter(s -> s.getDomain().equals(TestDomains.OS))
                .forEach(s -> domainSettingService.edit(TestDomains.OS,
                        new AdminDomainSettingRequest(false, s.getDisplayName(), s.getHint())));

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "documents[0].slug"), hasItem(linked.getSlug())))
                .andExpect(jsonPath(node(-linked.getId(), "id")).isEmpty())
                .andExpect(jsonPath(node(-hidden.getId(), "id")).isEmpty())
                .andExpect(jsonPath(node(-off.getId(), "id")).isEmpty());
    }

    @Test
    @DisplayName("주제 없는 문서의 역에도 내 진도가 실린다")
    void looseStationCarriesProgress() throws Exception {
        Document d = looseDoc(TestDomains.NETWORK, "괄호가 길면 앞부분 (열두 글자를 넘는 긴 설명이다)", "loose-p", "본문");
        Problem p = problem(d.getSlug());
        User me = fixtures.user(Role.USER);
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "O"));

        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(me)))
                .andExpect(jsonPath(node(-d.getId(), "shortName"), hasItem("괄호가 길면 앞부분")))
                .andExpect(jsonPath(node(-d.getId(), "solved"), hasItem(1)));
    }

    @Test
    @DisplayName("비로그인은 모두 어둡고, 로그인하면 반 켜짐과 켜짐이 실린다")
    void lightFollowsEditions() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "쿠키", 1000);
        Problem b = problem(doc(t, "입문 글", "본문").getSlug());
        Document advanced = doc(t, "심화 글", ADVANCED_BODY);
        Problem a = problem(advanced.getSlug());
        User me = fixtures.user(Role.USER);

        mockMvc.perform(get("/api/map")).andExpect(jsonPath(node(t, "light"), hasItem("NONE")));
        quizService.submit(me.getId(), new QuizSubmitRequest(b.getId(), "O"));
        mapOf(me).andExpect(jsonPath(node(t, "light"), hasItem("HALF")))
                .andExpect(jsonPath(node(t, "newProblems"), hasItem(0)));
        quizService.submit(me.getId(), new QuizSubmitRequest(a.getId(), "O"));
        mapOf(me).andExpect(jsonPath(node(t, "light"), hasItem("FULL")))
                .andExpect(jsonPath(node(t, "litAt")).isNotEmpty());

        problem(advanced.getSlug());   // 켜진 뒤에 붙은 문제
        mapOf(me).andExpect(jsonPath(node(t, "light"), hasItem("FULL")))
                .andExpect(jsonPath(node(t, "newProblems"), hasItem(1)));
    }

    @Test
    @DisplayName("기록이 아직 없어도 지금 다 맞힌 역은 켜진 역이다")
    void completeStationIsLitBeforeRecord() throws Exception {
        TopicQueueItem t = topic(TestDomains.NETWORK, "쿠키", 1000);
        Problem p = problem(doc(t, "입문 글", "본문").getSlug());
        User me = fixtures.user(Role.USER);
        fixtures.solve(me, p);

        mapOf(me).andExpect(jsonPath(node(t, "light"), hasItem("FULL")))
                .andExpect(jsonPath(node(t, "litAt"), hasItem((Object) null)));
    }

    @Test
    @DisplayName("주제 없는 문서의 역을 주제에 이으면 켜진 것도 따라간다")
    void lightFollowsRelinkedDocument() throws Exception {
        Document d = looseDoc(TestDomains.NETWORK, "직접 쓴 글", "loose-lit", "본문");
        Problem p = problem(d.getSlug());
        User me = fixtures.user(Role.USER);
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "O"));
        mapOf(me).andExpect(jsonPath(node(-d.getId(), "light"), hasItem("FULL")));

        TopicQueueItem t = topic(TestDomains.NETWORK, "이을 주제", 1000);
        documentRepository.updateTopicLink(d.getId(), t.getId(), false);
        problem(d.getSlug());   // 지금 다 맞힌 것이 아니라 기록으로 켜져 있어야 한다
        mapOf(me).andExpect(jsonPath(node(t, "light"), hasItem("FULL")))
                .andExpect(jsonPath(node(-d.getId(), "id")).isEmpty());
    }

    private ResultActions mapOf(User user) throws Exception {
        return mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(user)))
                .andExpect(status().isOk());
    }

    private static String node(TopicQueueItem t, String field) {
        return node(t.getId(), field);
    }

    private static String node(Long id, String field) {
        return "$.data.domains[*].topics[?(@.id==" + id + ")]." + field;
    }

    private Document looseDoc(DomainCode domain, String title, String slug, String body) {
        return documentRepository.saveAndFlush(Document.create(domain, title, slug, body, null, Set.of()));
    }

    private TopicQueueItem topic(DomainCode domain, String text, int sortOrder) {
        return topicRepository.save(TopicQueueItem.fresh(domain, text, null, sortOrder));
    }

    private Document doc(TopicQueueItem topic, String title, String body) {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Document d = Document.create(topic.getDomain(), title, "doc-" + key, body, null, Set.of());
        d.linkTopic(topic.getId());
        return documentRepository.saveAndFlush(d);
    }

    private Problem problem(String slug) {
        return problemRepository.save(Problem.create(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.OX,
                null, "지문 " + UUID.randomUUID(), "O", "해설", slug));
    }
}
