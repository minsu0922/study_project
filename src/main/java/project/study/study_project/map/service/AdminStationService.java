package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyCount;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.map.dto.AdminStationsResponse;
import project.study.study_project.map.dto.AdminStationsResponse.Item;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.ColorRow;
import project.study.study_project.map.repository.MapQueryRepository.TopicCount;
import project.study.study_project.map.repository.StationWatchRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 관리 콘솔 「역 공사」 — 공사 중인 역의 단계와 다음 할 일(설계 2026-12-02-station-admin-code-line). */
@Service
@RequiredArgsConstructor
public class AdminStationService {

    private final StationCatalog stationCatalog;
    private final DomainCatalog domainCatalog;
    private final MapQueryRepository mapRepository;
    private final StationWatchRepository watchRepository;
    private final TopicQueueItemRepository topicRepository;
    private final LearningPathStatsRepository statsRepository;

    @Transactional(readOnly = true)
    public AdminStationsResponse stations() {
        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));
        Map<Long, Long> waiting = counts(watchRepository.countByTopic());
        Map<Long, Long> docDrafts = counts(mapRepository.pendingDocumentDrafts());
        Map<Long, Long> problemDrafts = counts(mapRepository.pendingProblemDrafts());

        List<Item> building = new ArrayList<>();
        List<Item> noProblem = new ArrayList<>();
        Map<DomainCode, List<Station>> lines = stationCatalog.load();
        List<Long> emptyIds = lines.values().stream().flatMap(List::stream).filter(s -> s.docs().isEmpty())
                .map(Station::id).toList();
        Map<Long, TopicQueueItem> topics = topicRepository.findAllById(emptyIds).stream()
                .collect(Collectors.toMap(TopicQueueItem::getId, Function.identity()));
        List<String> slugs = lines.values().stream().flatMap(List::stream).flatMap(s -> s.docs().stream())
                .map(Station.Doc::slug).toList();
        Set<String> withProblems = slugs.isEmpty() ? Set.of() : statsRepository.countProblemsBySlug(slugs).stream()
                .map(KeyCount::getKey).collect(Collectors.toSet());

        lines.forEach((domain, stations) -> {
            String label = domainCatalog.displayName(domain);
            int color = colors.getOrDefault(domain, 1);
            for (Station s : stations) {
                if (s.docs().isEmpty()) {
                    TopicQueueItem t = topics.get(s.id());
                    long pending = docDrafts.getOrDefault(s.id(), 0L);
                    // 배치는 「글의 주제」가 없으면 그 주제로 문서를 쓰지 않는다
                    boolean boxed = t != null && t.getBeginnerTopicBox() != null;
                    int stage = pending > 0 ? 2 : boxed ? 1 : 0;
                    building.add(new Item(s.id(), s.shortName(), t == null ? s.title() : t.getTopic(), domain.value(), label,
                            color, "CONCEPT", stage, pending > 0 ? "REVIEW_DOCUMENT" : boxed ? "BATCH" : "TOPIC_BOX",
                            waiting.getOrDefault(s.id(), 0L), pending));
                } else if (s.docs().stream().noneMatch(d -> withProblems.contains(d.slug()))) {
                    noProblem.add(new Item(s.id(), s.shortName(), s.title(), domain.value(), label, color, "CONCEPT",
                            3, "REVIEW_PROBLEM", 0, 0));
                }
            }
        });

        List<Station> code = stationCatalog.loadCode();
        Set<Long> openCode = code.isEmpty() ? Set.of() : mapRepository.countProblemsByTopic(code.stream().map(Station::id).toList())
                .stream().map(TopicCount::getTopicId).collect(Collectors.toSet());
        for (Station s : code) {
            if (openCode.contains(s.id())) {
                continue;
            }
            long pending = problemDrafts.getOrDefault(s.id(), 0L);
            building.add(new Item(s.id(), s.shortName(), s.title(), CodeLine.CODE, CodeLine.LABEL, CodeLine.COLOR_NO, "CODE",
                    pending > 0 ? 2 : 1, pending > 0 ? "REVIEW_PROBLEM" : "BATCH", waiting.getOrDefault(s.id(), 0L), pending));
        }

        building.sort(Comparator.comparingInt(Item::stage).reversed().thenComparing(Comparator.comparingLong(Item::waiting).reversed()));
        long unused = topicRepository.findAllByKindOrderBySortOrderAsc(TopicKind.CODE).stream()
                .filter(t -> t.getUsedCount() == 0).count();
        return new AdminStationsResponse(building, noProblem, unused);
    }

    private static Map<Long, Long> counts(List<TopicCount> rows) {
        return rows.stream().collect(Collectors.toMap(TopicCount::getTopicId, TopicCount::getCnt));
    }
}
