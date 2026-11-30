package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.client.TopicLinkFinder;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.support.TopicBrief;
import project.study.study_project.map.domain.TopicLink;
import project.study.study_project.map.domain.TopicLinkSource;
import project.study.study_project.map.domain.TopicLinkStatus;
import project.study.study_project.map.dto.TopicLinkListResponse;
import project.study.study_project.map.dto.TopicLinkListResponse.Item;
import project.study.study_project.map.dto.TopicLinkListResponse.Station;
import project.study.study_project.map.repository.TopicLinkRepository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 이어지는 주제의 승인·거절·손으로 잇기, 그리고 후보 찾기의 앞뒤(재료 모으기, 걸러 저장하기). */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopicLinkService {

    /** 주제 하나가 쓸 수 있는 승인 쌍 수. 이어지는 곳이 많으면 어디로 갈지 고르기 어렵다. */
    public static final int MAX_PER_TOPIC = 2;

    /** 후보 찾기 한 번에 보내는 확인 전 주제 수. */
    public static final int CANDIDATE_BATCH = 20;

    private final TopicLinkRepository linkRepository;
    private final TopicQueueItemRepository topicRepository;
    private final DomainCatalog domainCatalog;

    /** 후보 찾기에 넘길 재료. 고른 주제의 그때 모습을 함께 담아, 부르는 사이 바뀐 주제를 가려낸다. */
    public record CandidateInput(List<TopicLinkFinder.Topic> topics, Set<Long> targetIds,
                                 List<TopicLinkFinder.Pair> decided) {
    }

    /** @param status null이면 전부 */
    @Transactional(readOnly = true)
    public TopicLinkListResponse list(TopicLinkStatus status) {
        List<TopicLink> all = linkRepository.findAll();
        Map<Long, TopicQueueItem> topics = topicRepository.findAllByKindOrderBySortOrderAsc(TopicKind.CONCEPT).stream()
                .collect(Collectors.toMap(TopicQueueItem::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        Map<Long, Integer> approved = approvedCounts(all);
        Map<DomainCode, String> labels = new HashMap<>();
        Set<DomainCode> enabled = new HashSet<>(domainCatalog.enabled());

        List<Item> items = all.stream()
                .filter(l -> status == null || l.getStatus() == status)
                .filter(l -> topics.containsKey(l.getTopicAId()) && topics.containsKey(l.getTopicBId()))
                .sorted(Comparator.comparing(TopicLink::getId).reversed())
                .map(l -> new Item(l.getId(), l.getStatus(), l.getSource(), l.getReason(), l.getDecidedAt(),
                        station(topics.get(l.getTopicAId()), approved, labels),
                        station(topics.get(l.getTopicBId()), approved, labels)))
                .toList();
        Map<TopicLinkStatus, Long> counts = all.stream()
                .collect(Collectors.groupingBy(TopicLink::getStatus, Collectors.counting()));
        long unchecked = topics.values().stream().filter(t -> isUnchecked(t, enabled)).count();
        return new TopicLinkListResponse(unchecked, CANDIDATE_BATCH, MAX_PER_TOPIC,
                counts.getOrDefault(TopicLinkStatus.CANDIDATE, 0L),
                counts.getOrDefault(TopicLinkStatus.APPROVED, 0L),
                counts.getOrDefault(TopicLinkStatus.REJECTED, 0L), items);
    }

    /** 손으로 잇는다. 후보나 거절로 남아 있던 쌍이면 그 행을 승인으로 바꾼다. */
    @Transactional
    public Long linkByHand(Long one, Long other, String reason) {
        if (one.equals(other)) {
            throw new BusinessException(ErrorCode.LINK_002, "같은 주제끼리는 이을 수 없습니다.");
        }
        TopicLink existing = linkRepository.findByTopicAIdAndTopicBId(Math.min(one, other), Math.max(one, other))
                .orElse(null);
        if (existing != null && existing.getStatus() == TopicLinkStatus.APPROVED) {
            throw new BusinessException(ErrorCode.LINK_002, "이미 이어진 주제입니다.");
        }
        requireConnectable(one, other);
        if (existing != null) {
            existing.changeReason(reason);
            existing.approve();
            return existing.getId();
        }
        return linkRepository.save(TopicLink.manual(one, other, reason)).getId();
    }

    @Transactional
    public void approve(Long id) {
        TopicLink link = find(id);
        if (link.getStatus() == TopicLinkStatus.APPROVED) {
            return;
        }
        requireConnectable(link.getTopicAId(), link.getTopicBId());
        link.approve();
    }

    @Transactional
    public void reject(Long id) {
        find(id).reject();
    }

    /** @return 확인 전 주제가 없으면 {@code targetIds}가 빈 재료 */
    @Transactional(readOnly = true)
    public CandidateInput candidateInput() {
        Set<DomainCode> enabled = new HashSet<>(domainCatalog.enabled());
        List<TopicQueueItem> items = topicRepository.findAllByKindOrderBySortOrderAsc(TopicKind.CONCEPT).stream()
                .filter(t -> enabled.contains(t.getDomain())).toList();
        Set<Long> targets = items.stream().filter(t -> isUnchecked(t, enabled)).limit(CANDIDATE_BATCH)
                .map(TopicQueueItem::getId).collect(Collectors.toSet());
        List<TopicLinkFinder.Pair> decided = linkRepository.findAll().stream()
                .map(l -> new TopicLinkFinder.Pair(l.getTopicAId(), l.getTopicBId())).toList();
        return new CandidateInput(items.stream().map(this::toFinderTopic).toList(), targets, decided);
    }

    /**
     * AI가 낸 쌍을 걸러 후보로 저장하고, 물어본 주제를 확인한 것으로 남긴다.
     * 모델 답은 믿지 않는다 — 없는 번호, 묻지 않은 주제, 같은 분야, 이미 있는 쌍, 상한을 넘는 쌍을 버린다.
     *
     * @return 저장한 후보 수
     */
    @Transactional
    public int saveCandidates(CandidateInput input, List<TopicLinkFinder.Suggestion> suggestions) {
        Map<Long, TopicQueueItem> topics = topicRepository.findAllByKindOrderBySortOrderAsc(TopicKind.CONCEPT).stream()
                .collect(Collectors.toMap(TopicQueueItem::getId, Function.identity()));
        Map<Long, TopicLinkFinder.Topic> asked = input.topics().stream()
                .collect(Collectors.toMap(TopicLinkFinder.Topic::id, Function.identity()));
        List<TopicLink> all = new ArrayList<>(linkRepository.findAll());
        Set<String> pairs = all.stream().map(l -> key(l.getTopicAId(), l.getTopicBId())).collect(Collectors.toSet());
        Map<Long, Integer> approved = approvedCounts(all);
        Map<Long, Integer> perTarget = new HashMap<>();

        int saved = 0;
        for (TopicLinkFinder.Suggestion s : suggestions) {
            if (s == null || s.topicId() == null || s.otherId() == null || !input.targetIds().contains(s.topicId())) {
                continue;
            }
            TopicQueueItem a = topics.get(s.topicId());
            TopicQueueItem b = topics.get(s.otherId());
            if (a == null || b == null || !asked.containsKey(s.otherId()) || a.getDomain().equals(b.getDomain())
                    || approved.getOrDefault(a.getId(), 0) >= MAX_PER_TOPIC
                    || approved.getOrDefault(b.getId(), 0) >= MAX_PER_TOPIC
                    || perTarget.getOrDefault(a.getId(), 0) >= MAX_PER_TOPIC
                    || !pairs.add(key(a.getId(), b.getId()))) {
                continue;
            }
            linkRepository.save(TopicLink.candidate(a.getId(), b.getId(), TopicLinkSource.AI, s.reason()));
            perTarget.merge(a.getId(), 1, Integer::sum);
            saved++;
        }

        LocalDateTime now = LocalDateTime.now();
        for (Long id : input.targetIds()) {
            TopicQueueItem t = topics.get(id);
            // 부르는 사이 관리자가 고친 주제는 옛 내용으로 물어본 것이라 확인 전으로 남긴다
            if (t != null && toFinderTopic(t).equals(asked.get(id))) {
                t.markLinkChecked(now);
            }
        }
        log.info("이어지는 주제 후보 찾기: 주제 {}개를 물어 후보 {}쌍을 저장했습니다(받은 답 {}쌍)",
                input.targetIds().size(), saved, suggestions.size());
        return saved;
    }

    private void requireConnectable(Long one, Long other) {
        TopicQueueItem a = topic(one);
        TopicQueueItem b = topic(other);
        if (a.getKind() != TopicKind.CONCEPT || b.getKind() != TopicKind.CONCEPT) {
            throw new BusinessException(ErrorCode.LINK_002, "개념 문서 주제끼리만 이을 수 있습니다.");
        }
        if (a.getDomain().equals(b.getDomain())) {
            throw new BusinessException(ErrorCode.LINK_002, "분야가 같은 주제는 이을 수 없습니다. 이미 같은 노선에 있습니다.");
        }
        Map<Long, Integer> approved = approvedCounts(linkRepository.findAll());
        for (TopicQueueItem t : List.of(a, b)) {
            if (approved.getOrDefault(t.getId(), 0) >= MAX_PER_TOPIC) {
                throw new BusinessException(ErrorCode.LINK_002, "「" + StationNames.of(t) + "」은(는) 이어진 주제가 이미 "
                        + MAX_PER_TOPIC + "곳입니다. 하나를 거절한 뒤 다시 이으세요.");
            }
        }
    }

    private static boolean isUnchecked(TopicQueueItem t, Set<DomainCode> enabled) {
        return t.getLinkCheckedAt() == null && enabled.contains(t.getDomain());
    }

    private static Map<Long, Integer> approvedCounts(List<TopicLink> links) {
        Map<Long, Integer> counts = new HashMap<>();
        links.stream().filter(l -> l.getStatus() == TopicLinkStatus.APPROVED).forEach(l -> {
            counts.merge(l.getTopicAId(), 1, Integer::sum);
            counts.merge(l.getTopicBId(), 1, Integer::sum);
        });
        return counts;
    }

    private Station station(TopicQueueItem t, Map<Long, Integer> approved, Map<DomainCode, String> labels) {
        return new Station(t.getId(), StationNames.of(t), t.getTopic(), t.getDomain().value(),
                labels.computeIfAbsent(t.getDomain(), domainCatalog::displayName),
                approved.getOrDefault(t.getId(), 0));
    }

    private TopicLinkFinder.Topic toFinderTopic(TopicQueueItem t) {
        TopicBrief brief = TopicBrief.parse(t.getMemo());
        return new TopicLinkFinder.Topic(t.getId(), t.getDomain().value(), t.getTopic(),
                brief == null ? null : brief.concepts(), brief == null ? null : brief.outOfScope());
    }

    private static String key(Long one, Long other) {
        return Math.min(one, other) + "-" + Math.max(one, other);
    }

    private TopicLink find(Long id) {
        return linkRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.LINK_001));
    }

    private TopicQueueItem topic(Long id) {
        return topicRepository.findById(Objects.requireNonNull(id))
                .orElseThrow(() -> new BusinessException(ErrorCode.TOPIC_001));
    }
}
