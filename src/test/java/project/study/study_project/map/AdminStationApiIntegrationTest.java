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
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.user.domain.Role;

import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리 콘솔 「역 공사」 API(설계 2026-12-02-station-admin-code-line). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class AdminStationApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private DocumentRepository documentRepository;

    @Test
    @DisplayName("공사 중인 분야 역·코드 역과 다음 할 일, 기다리는 사람 수, 문제 없는 열린 역을 준다")
    void listsStationsUnderConstruction() throws Exception {
        TopicQueueItem building = topicRepository.save(TopicQueueItem.fresh(TestDomains.NETWORK, "역 공사 테스트 공사 중", null, 9000));
        TopicQueueItem code = topicRepository.save(TopicQueueItem.fresh(TopicKind.CODE, TestDomains.LANGUAGE_RUNTIME,
                "역 공사 테스트 코드 주제", null, 9000));
        TopicQueueItem openNoProblem = topicRepository.save(TopicQueueItem.fresh(TestDomains.NETWORK, "역 공사 테스트 문제 없음", null, 9001));
        Document d = Document.create(TestDomains.NETWORK, "문제 없는 글", "doc-" + UUID.randomUUID().toString().substring(0, 8),
                "본문", null, Set.of());
        d.linkTopic(openNoProblem.getId());
        documentRepository.saveAndFlush(d);
        mockMvc.perform(put("/api/me/stations/" + building.getId() + "/watch")
                .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(fixtures.user(Role.USER)))).andExpect(status().isOk());

        String admin = fixtures.bearer(fixtures.user(Role.ADMIN));
        mockMvc.perform(get("/api/admin/stations").header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath(item("building", building, "next"), hasItem("TOPIC_BOX")))
                .andExpect(jsonPath(item("building", building, "waiting"), hasItem(1)))
                .andExpect(jsonPath(item("building", code, "kind"), hasItem("CODE")))
                .andExpect(jsonPath(item("building", code, "next"), hasItem("BATCH")))
                .andExpect(jsonPath(item("noProblem", openNoProblem, "next"), hasItem("REVIEW_PROBLEM")));
    }

    @Test
    @DisplayName("관리자가 아니면 403이다")
    void adminOnly() throws Exception {
        mockMvc.perform(get("/api/admin/stations").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(fixtures.user(Role.USER))))
                .andExpect(status().isForbidden());
    }

    private static String item(String list, TopicQueueItem t, String field) {
        return "$.data." + list + "[?(@.id==" + t.getId() + ")]." + field;
    }
}
