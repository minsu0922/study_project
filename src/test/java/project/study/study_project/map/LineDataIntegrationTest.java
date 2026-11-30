package project.study.study_project.map;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 노선도가 쓰는 저장값 — 노선 색, 이어지는 주제 쌍(V53·V55). */
@SpringBootTest(properties = "ratelimit.enabled=false")
@Transactional
class LineDataIntegrationTest {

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
    @DisplayName("주제를 지우면 그 주제가 든 쌍도 사라진다")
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
}
