package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.map.domain.StationOpen;
import project.study.study_project.map.repository.StationOpenRepository;
import project.study.study_project.map.repository.StationWatchRepository;
import project.study.study_project.notification.domain.NotificationType;
import project.study.study_project.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 새 역 — 역이 열린 때를 적고, 기다리던 사람에게 알린다(설계 2026-12-02-new-station).
 *
 * <p>문서가 공개되는 길이 여럿이라(배치·관리자 작성·업로드·숨김 풀기) 길마다 고리를 걸지 않고,
 * 노선도를 그릴 때 장부와 맞춰 본다.
 */
@Service
@RequiredArgsConstructor
public class StationOpenService {

    private final StationOpenRepository openRepository;
    private final StationWatchRepository watchRepository;
    private final TopicQueueItemRepository topicRepository;
    private final DomainCatalog domainCatalog;
    private final NotificationService notificationService;

    /**
     * 장부에 없는 열린 역을 적는다. 분야 역은 공개 문서가, 코드 역은 문제가 있으면 열린 것이다. 장부가 비어 있으면 열린 때 없이 적는다 — 안 그러면 기능을 켠 날 모든 역이 새 역이 된다.
     *
     * @return 역 번호 → 열린 때. 값이 null이면 장부 전부터 열려 있던 역이다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Map<Long, LocalDateTime> sync(List<Station> open) {
        Map<Long, LocalDateTime> ledger = new HashMap<>();
        openRepository.findAll().forEach(o -> ledger.put(o.getStationId(), o.getOpenedAt()));
        List<Station> fresh = open.stream().filter(s -> !ledger.containsKey(s.id())).toList();
        if (fresh.isEmpty()) {
            return ledger;   // 거의 모든 요청이 여기서 끝난다
        }
        boolean firstRun = ledger.isEmpty();
        LocalDateTime now = firstRun ? null : LocalDateTime.now();
        for (Station s : fresh) {
            ledger.put(s.id(), now);
            // 다른 요청이 먼저 적었으면 그쪽이 알린다
            if (openRepository.record(s.id(), now) == 1 && !firstRun) {
                notifyWatchers(s);
            }
        }
        return ledger;
    }

    private void notifyWatchers(Station s) {
        if (s.id() < 0) {
            return;   // 주제 없는 문서의 역은 공사 중이던 적이 없어 신청할 수 없었다
        }
        String line = s.code() ? CodeLine.LABEL : domainCatalog.displayName(s.domain());
        String message = "%s 노선에 %s역이 열렸어요".formatted(line, s.shortName());
        String link = "/#%s-%d".formatted(s.code() ? CodeLine.CODE : s.domain().value(), s.id());
        watchRepository.userIdsOf(s.id())
                .forEach(userId -> notificationService.notify(userId, null, NotificationType.STATION_OPENED, message, link));
        watchRepository.deleteAllByTopic(s.id());
    }

    /** 공사 중 역의 알림 신청. 이미 열린 역은 기다릴 것이 없어 막는다 */
    @Transactional
    public void watch(Long userId, Long topicId) {
        TopicKind kind = topicRepository.findById(topicId).map(t -> t.getKind())
                .orElseThrow(() -> new BusinessException(ErrorCode.TOPIC_001));
        if (kind == TopicKind.CODE ? watchRepository.hasPublicCodeProblem(topicId) : watchRepository.hasPublicDocument(topicId)) {
            throw new BusinessException(ErrorCode.MAP_001);
        }
        watchRepository.record(userId, topicId, LocalDateTime.now());
    }

    @Transactional
    public void unwatch(Long userId, Long topicId) {
        watchRepository.delete(userId, topicId);
    }

    @Transactional(readOnly = true)
    public List<Long> watching(Long userId) {
        return watchRepository.topicIdsOf(userId);
    }
}
