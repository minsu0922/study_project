package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyCount;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyProgress;
import project.study.study_project.map.domain.DocumentClear;
import project.study.study_project.map.domain.TopicLinkStatus;
import project.study.study_project.map.dto.MapResponse;
import project.study.study_project.map.dto.MapResponse.DocLink;
import project.study.study_project.map.dto.MapResponse.DomainNode;
import project.study.study_project.map.dto.MapResponse.LinkNode;
import project.study.study_project.map.dto.MapResponse.TopicNode;
import project.study.study_project.map.repository.DocumentClearRepository;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.ColorRow;
import project.study.study_project.map.repository.MapQueryRepository.TopicCount;
import project.study.study_project.map.repository.MapQueryRepository.TopicProgress;
import project.study.study_project.map.repository.TopicLinkRepository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 지도 조립 — 쿼리는 열네 번(역을 묶는 셋, 문제 수, 내 진도, 내 기록, 노선 색, 이어지는 주제, 새 역 장부, 내 알림 신청, 코드 역 넷)이고 역 수와 상관없다. */
@Service
@RequiredArgsConstructor
public class MapService {

    private final StationCatalog stationCatalog;
    private final MapQueryRepository mapRepository;
    private final LearningPathStatsRepository statsRepository;
    private final DomainCatalog domainCatalog;
    private final TopicLinkRepository linkRepository;
    private final DocumentClearRepository clearRepository;
    private final StationOpenService openService;

    /** @param userId 비로그인이면 null — 진도와 기록 쿼리를 건너뛰고 0으로 채운다. 새 역 장부에 쓰므로 읽기 전용이 아니다 */
    @Transactional
    public MapResponse map(Long userId) {
        Map<DomainCode, List<Station>> lines = stationCatalog.load();
        List<String> slugs = lines.values().stream().flatMap(List::stream)
                .flatMap(s -> s.docs().stream()).map(Station.Doc::slug).toList();

        Map<String, Long> totalBySlug = slugs.isEmpty() ? Map.of()
                : statsRepository.countProblemsBySlug(slugs).stream()
                        .collect(Collectors.toMap(KeyCount::getKey, KeyCount::getCnt));
        Map<String, KeyProgress> mineBySlug = userId == null || slugs.isEmpty() ? Map.of()
                : statsRepository.progressBySlug(userId, slugs).stream()
                        .collect(Collectors.toMap(KeyProgress::getKey, Function.identity()));
        Map<Long, DocumentClear> clears = userId == null ? Map.of()
                : clearRepository.findAllByUserId(userId).stream().filter(c -> c.getDocumentId() != null)
                        .collect(Collectors.toMap(DocumentClear::getDocumentId, Function.identity()));
        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));
        List<Station> codeStations = stationCatalog.loadCode();
        List<Long> codeIds = codeStations.stream().map(Station::id).toList();
        Map<Long, Long> codeTotals = codeIds.isEmpty() ? Map.of() : mapRepository.countProblemsByTopic(codeIds).stream()
                .collect(Collectors.toMap(TopicCount::getTopicId, TopicCount::getCnt));
        Map<Long, TopicProgress> codeMine = userId == null || codeIds.isEmpty() ? Map.of()
                : mapRepository.progressByTopic(userId, codeIds).stream()
                        .collect(Collectors.toMap(TopicProgress::getTopicId, Function.identity()));
        Map<Long, DocumentClear> codeClears = userId == null ? Map.of()
                : clearRepository.findAllByUserId(userId).stream().filter(c -> c.getTopicId() != null)
                        .collect(Collectors.toMap(DocumentClear::getTopicId, Function.identity()));

        List<Station> open = new ArrayList<>(lines.values().stream().flatMap(List::stream).filter(s -> !s.docs().isEmpty()).toList());
        codeStations.stream().filter(s -> codeTotals.getOrDefault(s.id(), 0L) > 0).forEach(open::add);
        Map<Long, LocalDateTime> opened = openService.sync(open);
        Set<Long> watching = userId == null ? Set.of() : new HashSet<>(openService.watching(userId));

        List<DomainNode> result = new ArrayList<>();
        lines.forEach((code, stations) -> result.add(new DomainNode(code.value(), domainCatalog.displayName(code),
                colors.getOrDefault(code, 1),
                stations.stream().map(s -> node(s, totalBySlug, mineBySlug, clears, opened.get(s.id()), watching.contains(s.id()))).toList(),
                "CONCEPT")));
        if (!codeStations.isEmpty()) {
            result.add(new DomainNode(CodeLine.CODE, CodeLine.LABEL, CodeLine.COLOR_NO, codeStations.stream()
                    .map(s -> codeNode(s, codeTotals.getOrDefault(s.id(), 0L), codeMine.get(s.id()), codeClears.get(s.id()),
                            opened.get(s.id()), watching.contains(s.id())))
                    .toList(), "CODE"));
        }
        return new MapResponse(result, links(lines));
    }

    /** 코드 역 — 문제를 다 맞히면 켜진다. 반만 켜지는 단계가 없다 */
    private static TopicNode codeNode(Station s, long total, TopicProgress mine, DocumentClear clear,
                                      LocalDateTime openedAt, boolean watching) {
        long attempted = mine == null ? 0 : mine.getAttempted(), solved = mine == null ? 0 : mine.getSolved();
        LocalDateTime litAt = clear == null ? null : clear.getStationLitAt();
        boolean lit = litAt != null || (total > 0 && solved == total);
        return new TopicNode(s.id(), s.title(), s.shortName(), s.description(), List.of(), total, attempted, solved,
                lit ? "FULL" : "NONE", litAt, lit ? total - solved : 0, openedAt, watching);
    }

    /** 두 주제가 모두 지도에 있고 분야가 다른 승인 쌍. 승인한 뒤 분야가 꺼지거나 같아진 쌍은 빠진다 */
    private List<LinkNode> links(Map<DomainCode, List<Station>> lines) {
        Map<Long, DomainCode> domainOf = lines.values().stream().flatMap(List::stream)
                .collect(Collectors.toMap(Station::id, Station::domain));
        return linkRepository.findAllByStatusOrderByTopicAIdAscTopicBIdAsc(TopicLinkStatus.APPROVED).stream()
                .filter(l -> domainOf.containsKey(l.getTopicAId()) && domainOf.containsKey(l.getTopicBId()))
                .filter(l -> !domainOf.get(l.getTopicAId()).equals(domainOf.get(l.getTopicBId())))
                .map(l -> new LinkNode(l.getTopicAId(), l.getTopicBId(), l.getReason()))
                .toList();
    }

    private static TopicNode node(Station s, Map<String, Long> totalBySlug, Map<String, KeyProgress> mineBySlug,
                                  Map<Long, DocumentClear> clears, LocalDateTime openedAt, boolean watching) {
        long total = 0, attempted = 0, solved = 0;
        int required = 0, complete = 0;
        LocalDateTime litAt = null;
        List<DocLink> links = new ArrayList<>();
        if (s.conceptSlug() != null) {
            // 진도 0/0 — 개념편 문제는 역 진도에 넣지 않아서, 화면은 개념편에 막대를 그리지 않는다
            links.add(new DocLink(s.conceptSlug(), s.title(), "CONCEPT", 0, 0));
        }
        for (Station.Doc d : s.docs()) {
            long docTotal = totalBySlug.getOrDefault(d.slug(), 0L);
            total += docTotal;
            KeyProgress p = mineBySlug.get(d.slug());
            if (p != null) {
                attempted += p.getAttempted();
                solved += p.getSolved();
            }
            DocumentClear clear = clears.get(d.id());
            if (clear != null && clear.getStationLitAt() != null && (litAt == null || clear.getStationLitAt().isBefore(litAt))) {
                litAt = clear.getStationLitAt();
            }
            if (docTotal > 0) {
                required++;
                // 기록은 다음 정답에서 남는다. 그전에도 다 맞힌 편이면 마친 것으로 그린다
                if (clear != null || (p != null && p.getSolved() == docTotal)) {
                    complete++;
                }
            }
            links.add(new DocLink(d.slug(), d.title(), d.advanced() ? "ADVANCED" : "BEGINNER",
                    docTotal, p == null ? 0 : p.getSolved()));
        }
        boolean lit = litAt != null || (required > 0 && complete == required);
        return new TopicNode(s.id(), s.title(), s.shortName(), s.description(), links, total, attempted, solved,
                lit ? "FULL" : complete > 0 ? "HALF" : "NONE", litAt, lit ? total - solved : 0, openedAt, watching);
    }
}
