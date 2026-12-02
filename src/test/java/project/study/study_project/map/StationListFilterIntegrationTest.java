package project.study.study_project.map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.domain.TopicKind;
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
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 목록 화면의 역 — 문제 목록의 역·코드 노선 거르기, 복습의 단계 수(2026-12-02 「5 노선 느낌 더하기」). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class StationListFilterIntegrationTest {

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

    @Test
    @DisplayName("역으로 거르면 그 역의 두 편 문제가 나오고, 줄마다 역을 찾을 열쇠가 실린다")
    void filtersProblemsByStation() throws Exception {
        TopicQueueItem topic = topicRepository.save(TopicQueueItem.fresh(TestDomains.NETWORK, "역 거르기 테스트", null, 9000));
        Document beginner = doc(topic, "doc-" + key());
        Document advanced = doc(topic, beginner.getSlug() + "-advanced");
        Problem a = problem(beginner.getSlug(), "역 거르기 입문 " + key());
        Problem b = problem(advanced.getSlug(), "역 거르기 심화 " + key());
        problem(null, "역 없는 문제 " + key());

        mockMvc.perform(get("/api/problems?station=" + topic.getId() + "&size=50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].id", containsInAnyOrder(a.getId().intValue(), b.getId().intValue())))
                .andExpect(jsonPath("$.data.content[*].documentSlug", everyItem(notNullValue())));
    }

    @Test
    @DisplayName("자바 코드 노선을 고르면 코드 주제에 이어진 문제만 나온다")
    void filtersCodeLine() throws Exception {
        TopicQueueItem code = topicRepository.save(TopicQueueItem.fresh(TopicKind.CODE, TestDomains.LANGUAGE_RUNTIME, "코드 노선 거르기", null, 9000));
        Problem linked = problem(null, "코드 노선 문제 " + key());
        linked.linkTopic(code.getId());
        problemRepository.flush();

        mockMvc.perform(get("/api/problems?codeLine=true&keyword=코드 노선 문제&size=50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].id", contains(linked.getId().intValue())))
                .andExpect(jsonPath("$.data.content[0].topicId").value(code.getId()));
    }

    @Test
    @DisplayName("복습 수에 단계마다 아직 졸업하지 않은 문제 수가 실린다")
    void reviewCountsByStage() throws Exception {
        User me = fixtures.user(Role.USER);
        Problem p = problem(null, "복습 단계 " + key());
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "X"));   // 틀리면 첫 역(1일)에 오른다

        mockMvc.perform(get("/api/me/reviews/counts").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages[0]").value(1))
                .andExpect(jsonPath("$.data.stages.length()").value(5));
    }

    private static String key() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private Document doc(TopicQueueItem topic, String slug) {
        Document d = Document.create(topic.getDomain(), "역 거르기 글", slug, "본문", null, Set.of());
        d.linkTopic(topic.getId());
        return documentRepository.saveAndFlush(d);
    }

    private Problem problem(String slug, String title) {
        return problemRepository.saveAndFlush(Problem.create(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.OX,
                title, "지문 " + key(), "O", "해설", slug));
    }
}
