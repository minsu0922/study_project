package project.study.study_project.map;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.domainsetting.domain.DomainSetting;
import project.study.study_project.domainsetting.support.LineColors;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.dto.AdminDomainCreateRequest;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.service.DomainSettingService;
import project.study.study_project.llm.service.TopicQueueService;
import project.study.study_project.map.domain.TopicLink;
import project.study.study_project.map.domain.TopicLinkSource;
import project.study.study_project.map.repository.TopicLinkRepository;
import project.study.study_project.user.domain.Role;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 노선도가 쓰는 저장값 — 역 이름, 노선 색, 환승 쌍(V53~V55). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class LineDataIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private TopicQueueService topicQueueService;
    @Autowired
    private TopicLinkRepository linkRepository;
    @Autowired
    private DomainSettingService domainSettingService;
    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("역 이름을 저장하고, 빈칸을 보내면 지운다")
    void savesAndClearsShortName() throws Exception {
        TopicQueueItem t = topic(TopicKind.CONCEPT, "TCP 연결 맺기");

        putShortName(t.getId(), "\" TCP 연결 \"", Role.ADMIN).andExpect(status().isOk());
        em.flush();
        mockMvc.perform(get("/api/admin/topic-queue/" + t.getId())
                        .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(Role.ADMIN)))
                .andExpect(jsonPath("$.data.shortName").value("TCP 연결"));

        putShortName(t.getId(), "\"  \"", Role.ADMIN).andExpect(status().isOk());
        assertThat(t.getShortName()).isNull();
    }

    @Test
    @DisplayName("역 이름은 20자까지, 코드 주제는 400, 없는 주제는 404, 관리자만")
    void rejectsBadShortName() throws Exception {
        TopicQueueItem t = topic(TopicKind.CONCEPT, "TCP 연결 맺기");
        TopicQueueItem code = topic(TopicKind.CODE, "초기화 순서");

        putShortName(t.getId(), "\"" + "가".repeat(20) + "\"", Role.ADMIN).andExpect(status().isOk());
        putShortName(t.getId(), "\"" + "가".repeat(21) + "\"", Role.ADMIN).andExpect(status().isBadRequest());
        putShortName(code.getId(), "\"초기화\"", Role.ADMIN).andExpect(status().isBadRequest());
        putShortName(Long.MAX_VALUE, "\"이름\"", Role.ADMIN).andExpect(status().isNotFound());
        putShortName(t.getId(), "\"이름\"", Role.USER).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("노선 색을 바꾸면 목록에 나오고, 1~16을 벗어나거나 비면 400")
    void changesLineColor() throws Exception {
        putColor("NETWORK", "16", Role.ADMIN).andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/domain-settings")
                        .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(Role.ADMIN)))
                .andExpect(jsonPath("$.data[?(@.code == 'NETWORK')].lineColor").value(16));

        putColor("NETWORK", "0", Role.ADMIN).andExpect(status().isBadRequest());
        putColor("NETWORK", "17", Role.ADMIN).andExpect(status().isBadRequest());
        putColor("NETWORK", "null", Role.ADMIN).andExpect(status().isBadRequest());
        putColor("NOPE_X", "3", Role.ADMIN).andExpect(status().isNotFound());
        putColor("NETWORK", "3", Role.USER).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("새 분야는 아무도 안 쓰는 색을 받고, 순서를 옮겨도 색이 그대로다")
    void newDomainGetsUnusedColor() {
        List<Integer> before = domainSettingService.findAll().stream().map(DomainSetting::getLineColor).toList();
        DomainCode code = DomainCode.of("MESSAGING");

        DomainSetting created = domainSettingService.create(new AdminDomainCreateRequest(code, "메시징", null));

        assertThat(created.getLineColor()).isBetween(1, LineColors.COUNT);
        assertThat(before).doesNotContain(created.getLineColor());

        int color = created.getLineColor();
        domainSettingService.move(code, DomainSettingService.Direction.UP);
        assertThat(created.getLineColor()).isEqualTo(color);
    }

    @Test
    @DisplayName("순서만 바뀐 같은 쌍은 DB가 막는다")
    void reversedPairIsDuplicate() {
        TopicQueueItem a = topic(TopicKind.CONCEPT, "트랜잭션");
        TopicQueueItem b = topic(TopicKind.CONCEPT, "@Transactional");
        linkRepository.saveAndFlush(TopicLink.candidate(b.getId(), a.getId(), TopicLinkSource.AI, "커밋과 롤백"));

        assertThatThrownBy(() -> linkRepository.saveAndFlush(TopicLink.manual(a.getId(), b.getId(), null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("주제를 지우면 그 주제의 환승도 사라진다")
    void deletingTopicRemovesItsLinks() {
        TopicQueueItem a = topic(TopicKind.CONCEPT, "트랜잭션");
        TopicQueueItem b = topic(TopicKind.CONCEPT, "@Transactional");
        Long id = linkRepository.saveAndFlush(TopicLink.manual(a.getId(), b.getId(), "커밋")).getId();

        topicQueueService.delete(a.getId());
        em.flush();
        em.clear();

        assertThat(linkRepository.findById(id)).isEmpty();
        assertThat(topicRepository.findById(b.getId())).isPresent();
    }

    private TopicQueueItem topic(TopicKind kind, String name) {
        return topicRepository.saveAndFlush(TopicQueueItem.fresh(kind, TestDomains.NETWORK,
                name + " " + System.nanoTime(), null, 1000));
    }

    private ResultActions putShortName(Long id, String json, Role role) throws Exception {
        return mockMvc.perform(put("/api/admin/topic-queue/" + id + "/short-name")
                .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(role))
                .contentType(APPLICATION_JSON).content("{\"shortName\":" + json + "}"));
    }

    private ResultActions putColor(String code, String json, Role role) throws Exception {
        return mockMvc.perform(put("/api/admin/domain-settings/" + code + "/line-color")
                .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(role))
                .contentType(APPLICATION_JSON).content("{\"lineColor\":" + json + "}"));
    }
}
