package project.study.study_project.map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.map.repository.StationWatchRepository;
import project.study.study_project.notification.domain.Notification;
import project.study.study_project.notification.domain.NotificationType;
import project.study.study_project.notification.repository.NotificationRepository;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 새 역 장부와 알림 신청(설계 2026-12-02-new-station). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class StationOpenIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private StationWatchRepository watchRepository;
    @Autowired
    private NotificationRepository notificationRepository;

    @Test
    @DisplayName("장부를 처음 적을 때 열려 있던 역은 열린 때가 없다")
    void firstLedgerHasNoOpenedAt() throws Exception {
        TopicQueueItem t = topic("TCP 연결");
        doc(t);

        mockMvc.perform(get("/api/map")).andExpect(status().isOk());
        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(t, "openedAt"), hasItem((Object) null)));
    }

    @Test
    @DisplayName("공사 중 역에 문서가 생기면 열린 때가 찍히고, 신청한 사람만 알림을 받는다")
    void openingNotifiesWatchers() throws Exception {
        doc(topic("이미 열린 역"));
        mockMvc.perform(get("/api/map")).andExpect(status().isOk());   // 장부를 연다
        TopicQueueItem building = topic("컨텍스트 스위칭");
        User watcher = fixtures.user(Role.USER);
        User other = fixtures.user(Role.USER);

        mockMvc.perform(put(watchUrl(building)).header(HttpHeaders.AUTHORIZATION, fixtures.bearer(watcher)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/map").header(HttpHeaders.AUTHORIZATION, fixtures.bearer(watcher)))
                .andExpect(jsonPath(node(building, "watching"), hasItem(true)));

        doc(building);
        mockMvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath(node(building, "openedAt"), hasItem(notNullValue())));
        mockMvc.perform(get("/api/map")).andExpect(status().isOk());   // 두 번 그려도 알림은 한 번

        List<Notification> got = notificationRepository.findByUserIdOrderByIdDesc(watcher.getId(), Pageable.unpaged()).getContent();
        assertThat(got).singleElement().satisfies(n -> {
            assertThat(n.getType()).isEqualTo(NotificationType.STATION_OPENED);
            assertThat(n.getMessage()).contains("컨텍스트 스위칭역이 열렸어요");
            assertThat(n.getLink()).isEqualTo("/#" + building.getDomain().value() + "-" + building.getId());
        });
        assertThat(notificationRepository.findByUserIdOrderByIdDesc(other.getId(), Pageable.unpaged())).isEmpty();
        assertThat(watchRepository.topicIdsOf(watcher.getId())).isEmpty();
    }

    @Test
    @DisplayName("두 번 신청해도 한 줄이고, 취소하면 지워진다")
    void watchIsIdempotentAndCancellable() throws Exception {
        TopicQueueItem building = topic("가상 메모리");
        User me = fixtures.user(Role.USER);
        String bearer = fixtures.bearer(me);

        mockMvc.perform(put(watchUrl(building)).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mockMvc.perform(put(watchUrl(building)).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        assertThat(watchRepository.topicIdsOf(me.getId())).containsExactly(building.getId());

        mockMvc.perform(delete(watchUrl(building)).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        assertThat(watchRepository.topicIdsOf(me.getId())).isEmpty();
    }

    @Test
    @DisplayName("이미 열린 역은 409, 없는 주제는 404, 비로그인은 401이다")
    void watchRejectsOpenMissingAndAnonymous() throws Exception {
        TopicQueueItem open = topic("DNS");
        doc(open);
        String bearer = fixtures.bearer(fixtures.user(Role.USER));

        mockMvc.perform(put(watchUrl(open)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("MAP_001"));
        mockMvc.perform(put("/api/me/stations/999999999/watch").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(watchUrl(open))).andExpect(status().isUnauthorized());
    }

    private static String watchUrl(TopicQueueItem t) {
        return "/api/me/stations/" + t.getId() + "/watch";
    }

    private static String node(TopicQueueItem t, String field) {
        return "$.data.domains[*].topics[?(@.id==" + t.getId() + ")]." + field;
    }

    private TopicQueueItem topic(String text) {
        return topicRepository.save(TopicQueueItem.fresh(TestDomains.NETWORK, text, null, 1000));
    }

    private void doc(TopicQueueItem topic) {
        Document d = Document.create(topic.getDomain(), topic.getTopic(), "doc-" + UUID.randomUUID().toString().substring(0, 8),
                "본문", null, Set.of());
        d.linkTopic(topic.getId());
        documentRepository.saveAndFlush(d);
    }
}
