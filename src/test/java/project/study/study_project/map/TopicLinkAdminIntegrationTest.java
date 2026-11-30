package project.study.study_project.map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.client.TopicLinkFinder;
import project.study.study_project.llm.client.TopicLinkFinder.Suggestion;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.dto.AdminDomainSettingRequest;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.service.DomainSettingService;
import project.study.study_project.map.domain.TopicLink;
import project.study.study_project.map.domain.TopicLinkSource;
import project.study.study_project.map.domain.TopicLinkStatus;
import project.study.study_project.map.repository.TopicLinkRepository;
import project.study.study_project.user.domain.Role;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 이어지는 주제 관리 API와, 승인한 쌍만 지도에 나오는지. 모델은 가짜다. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class TopicLinkAdminIntegrationTest {

    private static final String BASE = "/api/admin/topic-links";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private TopicLinkRepository linkRepository;
    @Autowired
    private DomainSettingService domainSettingService;
    @Autowired
    private EntityManager em;
    @MockitoBean
    private TopicLinkFinder finder;

    private TopicQueueItem net;
    private TopicQueueItem os;
    private TopicQueueItem db;

    @BeforeEach
    void setUp() {
        linkRepository.deleteAll();
        topicRepository.deleteAll();
        net = topic(TestDomains.NETWORK, "쿠키 — 앞 요청을 기억하는 법");
        os = topic(TestDomains.OS, "스레드");
        db = topic(TestDomains.DATABASE, "트랜잭션");
    }

    @Test
    @DisplayName("손으로 이으면 바로 승인이고, 지도에 나온다")
    void linkByHandShowsOnMap() throws Exception {
        link(net, os, "같은 장치").andExpect(status().isCreated());

        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.links.length()").value(1))
                .andExpect(jsonPath("$.data.links[0].a").value(net.getId()))
                .andExpect(jsonPath("$.data.links[0].b").value(os.getId()))
                .andExpect(jsonPath("$.data.links[0].reason").value("같은 장치"));
        list("APPROVED").andExpect(jsonPath("$.data.links[0].a.name").value("쿠키"))
                .andExpect(jsonPath("$.data.links[0].a.approvedCount").value(1))
                .andExpect(jsonPath("$.data.approved").value(1));
    }

    @Test
    @DisplayName("후보와 거절한 쌍은 지도에 없다")
    void onlyApprovedOnMap() throws Exception {
        TopicLink candidate = linkRepository.saveAndFlush(
                TopicLink.candidate(net.getId(), os.getId(), TopicLinkSource.AI, "장치"));
        expectMapLinks(0);

        act(candidate, "approve").andExpect(status().isOk());
        expectMapLinks(1);

        act(candidate, "reject").andExpect(status().isOk());
        expectMapLinks(0);
    }

    @Test
    @DisplayName("분야가 꺼지거나 승인 뒤 분야가 같아진 쌍은 지도에서 빠진다")
    void hidesDisabledAndSameDomainPairs() throws Exception {
        link(net, os, null).andExpect(status().isCreated());
        link(net, db, null).andExpect(status().isCreated());
        expectMapLinks(2);

        domainSettingService.findAll().stream().filter(s -> s.getDomain().equals(TestDomains.OS))
                .forEach(s -> domainSettingService.edit(TestDomains.OS,
                        new AdminDomainSettingRequest(false, s.getDisplayName(), s.getHint())));
        expectMapLinks(1);

        db.edit(TestDomains.NETWORK, db.getTopic(), null);
        expectMapLinks(0);
    }

    @Test
    @DisplayName("같은 분야, 같은 주제, 코드 주제, 이미 이은 쌍은 409, 없는 주제는 404")
    void rejectsUnconnectable() throws Exception {
        TopicQueueItem net2 = topic(TestDomains.NETWORK, "세션");
        TopicQueueItem code = topicRepository.save(
                TopicQueueItem.fresh(TopicKind.CODE, TestDomains.DATABASE, "코드 주제", null, 9));
        link(net, net2, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value(containsString("분야가 같은")));
        link(net, net, null).andExpect(status().isConflict());
        link(net, code, null).andExpect(status().isConflict());
        link(net, os, null).andExpect(status().isCreated());
        link(os, net, null).andExpect(status().isConflict());
        post("{\"topicId\":" + net.getId() + ",\"otherId\":999999999}", Role.ADMIN).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("한 주제는 승인 2곳까지고, 막힐 때 어느 주제가 찼는지 알려 준다")
    void capsAtTwo() throws Exception {
        TopicQueueItem sec = topic(TestDomains.SECURITY, "인증");
        link(net, os, null).andExpect(status().isCreated());
        link(net, db, null).andExpect(status().isCreated());
        TopicLink third = linkRepository.saveAndFlush(
                TopicLink.candidate(net.getId(), sec.getId(), TopicLinkSource.AI, null));

        act(third, "approve").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value(containsString("쿠키")));
        link(sec, net, null).andExpect(status().isConflict());

        act(linkRepository.findAll().get(0), "reject");
        act(third, "approve").andExpect(status().isOk());
    }

    @Test
    @DisplayName("거절한 쌍을 손으로 이으면 같은 행이 승인으로 바뀐다")
    void relinkReusesRow() throws Exception {
        TopicLink rejected = TopicLink.candidate(net.getId(), os.getId(), TopicLinkSource.AI, "옛 이유");
        rejected.reject();
        linkRepository.saveAndFlush(rejected);

        link(os, net, "").andExpect(status().isCreated());

        List<TopicLink> all = linkRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getStatus()).isEqualTo(TopicLinkStatus.APPROVED);
        assertThat(all.get(0).getReason()).isEqualTo("옛 이유");
    }

    @Test
    @DisplayName("후보 찾기 — 모델 답을 거르고, 물어본 주제를 확인한 것으로 남긴다")
    void savesFilteredCandidates() throws Exception {
        TopicQueueItem net2 = topic(TestDomains.NETWORK, "세션");
        linkRepository.saveAndFlush(TopicLink.candidate(os.getId(), db.getId(), TopicLinkSource.AI, "이미 있음"));
        when(finder.find(any(), any(), any(), anyInt())).thenReturn(List.of(
                new Suggestion(net.getId(), os.getId(), "맞는 후보"),
                new Suggestion(os.getId(), net.getId(), "뒤집힌 같은 쌍"),
                new Suggestion(net.getId(), net2.getId(), "같은 분야"),
                new Suggestion(db.getId(), os.getId(), "이미 있는 쌍"),
                new Suggestion(net.getId(), 999999999L, "없는 번호"),
                new Suggestion(null, os.getId(), "번호 빠짐")));

        candidates(Role.ADMIN).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.asked").value(4))
                .andExpect(jsonPath("$.data.saved").value(1));

        assertThat(linkRepository.findAll()).extracting(TopicLink::getReason)
                .containsExactlyInAnyOrder("이미 있음", "맞는 후보");
        assertThat(List.of(net, os, db, net2)).allMatch(t -> t.getLinkCheckedAt() != null);
        list(null).andExpect(jsonPath("$.data.uncheckedTopics").value(0));
    }

    @Test
    @DisplayName("상한이 찬 주제의 후보는 버리고, 한 주제에 두 쌍까지만 저장한다")
    void candidateCaps() throws Exception {
        TopicQueueItem sec = topic(TestDomains.SECURITY, "인증");
        TopicQueueItem lang = topic(TestDomains.LANGUAGE_RUNTIME, "볼러타일");
        link(db, os, null);
        link(db, sec, null);
        when(finder.find(any(), any(), any(), anyInt())).thenReturn(List.of(
                new Suggestion(net.getId(), db.getId(), "상대가 참"),
                new Suggestion(net.getId(), os.getId(), "1"),
                new Suggestion(net.getId(), sec.getId(), "2"),
                new Suggestion(net.getId(), lang.getId(), "3")));

        candidates(Role.ADMIN).andExpect(jsonPath("$.data.saved").value(2));
    }

    @Test
    @DisplayName("확인 전 주제가 없으면 모델을 부르지 않고, 호출이 실패하면 확인 전으로 남는다")
    void skipsOrKeepsUnchecked() throws Exception {
        when(finder.find(any(), any(), any(), anyInt())).thenThrow(new BusinessException(ErrorCode.LLM_003, "실패"));
        candidates(Role.ADMIN).andExpect(status().isBadGateway());
        assertThat(net.getLinkCheckedAt()).isNull();

        topicRepository.findAll().forEach(t -> t.markLinkChecked(java.time.LocalDateTime.now()));
        org.mockito.Mockito.clearInvocations(finder);
        candidates(Role.ADMIN).andExpect(status().isOk()).andExpect(jsonPath("$.data.asked").value(0));
        verify(finder, never()).find(any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("부르는 사이 고친 주제는 확인 전으로 남는다")
    void keepsEditedTopicUnchecked() throws Exception {
        when(finder.find(any(), any(), any(), anyInt())).thenAnswer(inv -> {
            net.edit(TestDomains.NETWORK, "쿠키와 세션", null);
            topicRepository.saveAndFlush(net);
            return List.of();
        });

        candidates(Role.ADMIN).andExpect(status().isOk());

        assertThat(net.getLinkCheckedAt()).isNull();
        assertThat(os.getLinkCheckedAt()).isNotNull();
    }

    @Test
    @DisplayName("관리자만 쓴다")
    void adminOnly() throws Exception {
        candidates(Role.USER).andExpect(status().isForbidden());
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("지도에 노선 색·역 이름·설명이 실린다")
    void mapCarriesLineData() throws Exception {
        domainSettingService.findAll().stream().filter(d -> d.getDomain().equals(TestDomains.NETWORK))
                .forEach(d -> d.changeLineColor(7));
        ReflectionTestUtils.setField(os, "shortName", "스레드역");
        em.flush();

        String body = mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<Integer>>read(body, "$.data.domains[?(@.code=='NETWORK')].colorNo")).containsExactly(7);
        String netNode = "$.data.domains[*].topics[?(@.id==" + net.getId() + ")]";
        assertThat(JsonPath.<List<String>>read(body, netNode + ".shortName")).containsExactly("쿠키");
        assertThat(JsonPath.<List<String>>read(body, netNode + ".description")).containsExactly("앞 요청을 기억하는 법");
        assertThat(JsonPath.<List<String>>read(body, "$.data.domains[*].topics[?(@.id==" + os.getId() + ")].shortName"))
                .containsExactly("스레드역");
    }

    private TopicQueueItem topic(DomainCode domain, String text) {
        return topicRepository.saveAndFlush(TopicQueueItem.fresh(domain, text, null, 1000));
    }

    private void expectMapLinks(int n) throws Exception {
        em.flush();
        mockMvc.perform(get("/api/map")).andExpect(jsonPath("$.data.links.length()").value(n));
    }

    private ResultActions link(TopicQueueItem one, TopicQueueItem other, String reason) throws Exception {
        String r = reason == null ? "null" : "\"" + reason + "\"";
        return post("{\"topicId\":" + one.getId() + ",\"otherId\":" + other.getId() + ",\"reason\":" + r + "}", Role.ADMIN);
    }

    private ResultActions post(String json, Role role) throws Exception {
        return mockMvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE)
                        .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(role))
                        .contentType(APPLICATION_JSON).content(json));
    }

    private ResultActions act(TopicLink link, String action) throws Exception {
        return mockMvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post(BASE + "/" + link.getId() + "/" + action)
                        .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(Role.ADMIN)));
    }

    private ResultActions candidates(Role role) throws Exception {
        return mockMvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE + "/candidates")
                        .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(role)));
    }

    private ResultActions list(String status) throws Exception {
        em.flush();
        return mockMvc.perform(get(BASE + (status == null ? "" : "?status=" + status))
                .header(HttpHeaders.AUTHORIZATION, fixtures.bearer(Role.ADMIN)));
    }
}
