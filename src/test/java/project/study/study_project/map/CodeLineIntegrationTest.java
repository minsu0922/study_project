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
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.map.service.CodeLine;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.dto.QuizSubmitResponse;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 자바 코드 노선 — 지도에 서는지, 다 맞히면 켜지는지, 도장첩과 알림 신청(설계 2026-12-02-station-admin-code-line). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class CodeLineIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private ProblemRepository problemRepository;
    @Autowired
    private QuizService quizService;

    @Test
    @DisplayName("코드 주제가 자바 코드 노선의 역으로 서고, 문제가 없는 주제는 공사 중이다")
    void codeLineOnMap() throws Exception {
        TopicQueueItem open = codeTopic("코드 노선 테스트 열린 역");
        TopicQueueItem building = codeTopic("코드 노선 테스트 공사 중 역");
        codeProblem(open);
        codeProblem(open);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.domains[?(@.code=='" + CodeLine.CODE + "')].kind", hasItem("CODE")))
                .andExpect(jsonPath(node(open, "problemTotal"), hasItem(2)))
                .andExpect(jsonPath(node(open, "documents.length()"), hasItem(0)))
                .andExpect(jsonPath(node(building, "problemTotal"), hasItem(0)));
    }

    @Test
    @DisplayName("코드 역의 문제를 다 맞히면 그 자리에서 불이 켜지고 레벨과 도장첩에 잡힌다")
    void solvingAllLightsCodeStation() throws Exception {
        TopicQueueItem topic = codeTopic("코드 노선 테스트 불 켜기");
        Problem a = codeProblem(topic);
        Problem b = codeProblem(topic);
        User me = fixtures.user(Role.USER);

        QuizSubmitResponse first = quizService.submit(me.getId(), new QuizSubmitRequest(a.getId(), "O"));
        assertThat(first.arrival()).as("하나만 맞히면 아직이다").isNull();
        QuizSubmitResponse second = quizService.submit(me.getId(), new QuizSubmitRequest(b.getId(), "O"));

        assertThat(second.arrival()).isNotNull();
        assertThat(second.arrival().light()).isEqualTo("FULL");
        assertThat(second.arrival().lineCode()).isEqualTo(CodeLine.CODE);
        assertThat(second.arrival().stationId()).isEqualTo(topic.getId());
        assertThat(second.arrival().litCount()).isEqualTo(1);

        String bearer = fixtures.bearer(me);
        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath(node(topic, "light"), hasItem("FULL")))
                .andExpect(jsonPath(node(topic, "solved"), hasItem(2)));
        mockMvc.perform(get("/api/me/stations").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.data.litCount").value(1))
                .andExpect(jsonPath("$.data.stamps[0].lineCode").value(CodeLine.CODE));
    }

    @Test
    @DisplayName("공사 중인 코드 역은 알림을 신청할 수 있고, 문제가 있는 역은 409다")
    void watchCodeStation() throws Exception {
        TopicQueueItem building = codeTopic("코드 노선 테스트 알림");
        TopicQueueItem open = codeTopic("코드 노선 테스트 알림 열린 역");
        codeProblem(open);
        String bearer = fixtures.bearer(fixtures.user(Role.USER));

        mockMvc.perform(put("/api/me/stations/" + building.getId() + "/watch").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/me/stations/" + open.getId() + "/watch").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict());
    }

    private static String node(TopicQueueItem t, String field) {
        return "$.data.domains[*].topics[?(@.id==" + t.getId() + ")]." + field;
    }

    private TopicQueueItem codeTopic(String text) {
        return topicRepository.save(TopicQueueItem.fresh(TopicKind.CODE, TestDomains.LANGUAGE_RUNTIME, text, null, 9000));
    }

    private Problem codeProblem(TopicQueueItem topic) {
        Problem p = Problem.create(TestDomains.LANGUAGE_RUNTIME, Difficulty.BEGINNER, ProblemType.OX, null,
                "코드 지문 " + UUID.randomUUID(), "O", "해설", null);
        p.attachCode("class Main { public static void main(String[] a) { System.out.println(\"" + UUID.randomUUID() + "\"); } }", "java");
        p.linkTopic(topic.getId());
        return problemRepository.saveAndFlush(p);
    }
}
