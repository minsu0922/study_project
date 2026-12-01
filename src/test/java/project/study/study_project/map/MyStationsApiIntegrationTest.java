package project.study.study_project.map;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 내가 켠 역 API — 레벨, 도장, 최근 노선과 빠지는 기록. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class MyStationsApiIntegrationTest {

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
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("로그인해야 볼 수 있다")
    void needsLogin() throws Exception {
        mockMvc.perform(get("/api/me/stations")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("아무것도 안 켰으면 견습이고 도장이 없다")
    void emptyAtFirst() throws Exception {
        mine(fixtures.user(Role.USER))
                .andExpect(jsonPath("$.data.litCount").value(0))
                .andExpect(jsonPath("$.data.level").value("APPRENTICE"))
                .andExpect(jsonPath("$.data.nextLevelAt").value(1))
                .andExpect(jsonPath("$.data.lastLine").value(nullValue()))
                .andExpect(jsonPath("$.data.stamps", hasSize(0)));
    }

    @Test
    @DisplayName("켠 역이 최근 것부터 도장으로 오고, 반만 켠 역은 최근 노선으로만 친다")
    void stampsAreNewestFirst() throws Exception {
        User me = fixtures.user(Role.USER);
        solve(me, problem(doc(topic(TestDomains.NETWORK, "먼저 켠 역"))));
        solve(me, problem(doc(topic(TestDomains.SECURITY, "나중에 켠 역"))));
        TopicQueueItem half = topic(TestDomains.DATABASE, "반 켠 역");
        Problem b = problem(doc(half));
        problem(doc(half));
        solve(me, b);

        mine(me).andExpect(jsonPath("$.data.litCount").value(2))
                .andExpect(jsonPath("$.data.level").value("ASSISTANT"))
                .andExpect(jsonPath("$.data.lastLine").value("DATABASE"))
                .andExpect(jsonPath("$.data.stamps[*].stationName", contains("나중에 켠 역", "먼저 켠 역")))
                .andExpect(jsonPath("$.data.stamps[0].lineCode").value("SECURITY"))
                .andExpect(jsonPath("$.data.stamps[0].litAt").isNotEmpty());
    }

    @Test
    @DisplayName("예전에 다 맞힌 역은 홈을 열 때 기록된다")
    void oldProgressIsSettled() throws Exception {
        User me = fixtures.user(Role.USER);
        fixtures.solve(me, problem(doc(topic(TestDomains.NETWORK, "옛 역"))));

        mine(me).andExpect(jsonPath("$.data.litCount").value(1))
                .andExpect(jsonPath("$.data.stamps[0].stationName").value("옛 역"));
    }

    @Test
    @DisplayName("문서가 지워진 역은 도장에서 빠지고 켠 수에는 남는다")
    void deletedStationKeepsCount() throws Exception {
        User me = fixtures.user(Role.USER);
        Document d = doc(topic(TestDomains.NETWORK, "지울 역"));
        solve(me, problem(d));
        jdbc.update("delete from document where id = ?", d.getId());
        em.clear();

        mine(me).andExpect(jsonPath("$.data.litCount").value(1))
                .andExpect(jsonPath("$.data.stamps", hasSize(0)));
    }

    @Test
    @DisplayName("노선도의 편마다 문제 수와 맞힌 수가 실린다")
    void mapCarriesEditionProgress() throws Exception {
        User me = fixtures.user(Role.USER);
        TopicQueueItem t = topic(TestDomains.NETWORK, "쿠키");
        Document d = doc(t);
        solve(me, problem(d));
        problem(d);

        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(me)))
                .andExpect(jsonPath(doc0(t, "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(doc0(t, "solved"), hasItem(1)));
    }

    private static String doc0(TopicQueueItem t, String field) {
        return "$.data.domains[*].topics[?(@.id==" + t.getId() + ")].documents[0]." + field;
    }

    private ResultActions mine(User user) throws Exception {
        em.flush();
        return mockMvc.perform(get("/api/me/stations").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(user)))
                .andExpect(status().isOk());
    }

    private void solve(User me, Problem p) {
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "O"));
    }

    private TopicQueueItem topic(DomainCode domain, String text) {
        return topicRepository.save(TopicQueueItem.fresh(domain, text, null, 1000));
    }

    private Document doc(TopicQueueItem topic) {
        Document d = Document.create(topic.getDomain(), "글", "doc-" + UUID.randomUUID(), "본문", null, Set.of());
        d.linkTopic(topic.getId());
        return documentRepository.saveAndFlush(d);
    }

    private Problem problem(Document doc) {
        return problemRepository.saveAndFlush(Problem.create(doc.getDomain(), Difficulty.BEGINNER, ProblemType.OX,
                null, "지문 " + UUID.randomUUID(), "O", "해설", doc.getSlug()));
    }
}
