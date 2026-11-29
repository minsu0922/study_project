package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyCount;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyProgress;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.client.DocumentEdition;
import project.study.study_project.map.domain.TopicLinkStatus;
import project.study.study_project.map.dto.MapResponse;
import project.study.study_project.map.dto.MapResponse.DocLink;
import project.study.study_project.map.dto.MapResponse.DomainNode;
import project.study.study_project.map.dto.MapResponse.LinkNode;
import project.study.study_project.map.dto.MapResponse.TopicNode;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.ColorRow;
import project.study.study_project.map.repository.MapQueryRepository.DocRow;
import project.study.study_project.map.repository.MapQueryRepository.TopicRow;
import project.study.study_project.map.repository.TopicLinkRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 지도 조립 — 쿼리는 여섯 번(주제, 문서, 문제 수, 내 진도, 노선 색, 환승)이고 주제 수와 상관없다. */
@Service
@RequiredArgsConstructor
public class MapService {

    private final MapQueryRepository mapRepository;
    private final LearningPathStatsRepository statsRepository;
    private final DomainCatalog domainCatalog;
    private final TopicLinkRepository linkRepository;

    /** @param userId 비로그인이면 null — 진도 쿼리를 건너뛰고 0으로 채운다 */
    @Transactional(readOnly = true)
    public MapResponse map(Long userId) {
        List<DomainCode> domains = domainCatalog.enabled();
        List<TopicRow> topics = domains.isEmpty() ? List.of() : mapRepository.conceptTopics(domains);
        List<Long> topicIds = topics.stream().map(TopicRow::getId).toList();
        List<DocRow> docs = topicIds.isEmpty() ? List.of() : mapRepository.linkedDocuments(topicIds);
        List<String> slugs = docs.stream().map(DocRow::getSlug).toList();

        Map<String, Long> totalBySlug = slugs.isEmpty() ? Map.of()
                : statsRepository.countProblemsBySlug(slugs).stream()
                        .collect(Collectors.toMap(KeyCount::getKey, KeyCount::getCnt));
        Map<String, KeyProgress> mineBySlug = userId == null || slugs.isEmpty() ? Map.of()
                : statsRepository.progressBySlug(userId, slugs).stream()
                        .collect(Collectors.toMap(KeyProgress::getKey, Function.identity()));

        Map<Long, List<DocRow>> docsByTopic = docs.stream().collect(Collectors.groupingBy(DocRow::getTopicId));
        // DomainCode는 record라 equals로 묶인다 — 분야 순서는 아래에서 등록부 순서로 다시 뽑는다
        Map<DomainCode, List<TopicNode>> nodesByDomain = new HashMap<>();
        for (TopicRow t : topics) {
            List<DocRow> mine = docsByTopic.getOrDefault(t.getId(), List.of());
            long total = 0, attempted = 0, solved = 0;
            List<DocLink> links = new ArrayList<>();
            for (DocRow d : mine) {
                total += totalBySlug.getOrDefault(d.getSlug(), 0L);
                KeyProgress p = mineBySlug.get(d.getSlug());
                if (p != null) {
                    attempted += p.getAttempted();
                    solved += p.getSolved();
                }
                links.add(new DocLink(d.getSlug(), d.getTitle(), editionOf(d)));
            }
            nodesByDomain.computeIfAbsent(t.getDomain(), k -> new ArrayList<>())
                    .add(new TopicNode(t.getId(), titleOf(t, mine),
                            StationNames.of(t.getShortName(), t.getTopic()),
                            StationNames.description(t.getTopic()), links, total, attempted, solved));
        }

        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));
        List<DomainNode> result = new ArrayList<>();
        for (DomainCode code : domains) {
            List<TopicNode> nodes = nodesByDomain.get(code);
            if (nodes != null) {
                result.add(new DomainNode(code.value(), domainCatalog.displayName(code),
                        colors.getOrDefault(code, 1), nodes));
            }
        }
        return new MapResponse(result, links(topics));
    }

    /** 두 주제가 모두 지도에 있고 분야가 다른 승인 쌍. 승인한 뒤 분야가 꺼지거나 같아진 쌍은 빠진다 */
    private List<LinkNode> links(List<TopicRow> topics) {
        Map<Long, DomainCode> domainOf = topics.stream().collect(Collectors.toMap(TopicRow::getId, TopicRow::getDomain));
        return linkRepository.findAllByStatusOrderByTopicAIdAscTopicBIdAsc(TopicLinkStatus.APPROVED).stream()
                .filter(l -> domainOf.containsKey(l.getTopicAId()) && domainOf.containsKey(l.getTopicBId()))
                .filter(l -> !domainOf.get(l.getTopicAId()).equals(domainOf.get(l.getTopicBId())))
                .map(l -> new LinkNode(l.getTopicAId(), l.getTopicBId(), l.getReason()))
                .toList();
    }

    private static String editionOf(DocRow d) {
        DocumentEdition e = ClaudeDocumentGenerator.editionOf(d.getContentMd());
        return e == DocumentEdition.ADVANCED ? "ADVANCED" : "BEGINNER";
    }

    /** 입문편 제목, 없으면 첫 문서 제목, 문서가 없으면 줄인 주제 문장 */
    private static String titleOf(TopicRow topic, List<DocRow> docs) {
        if (docs.isEmpty()) {
            return StationNames.shorten(topic.getTopic());
        }
        return docs.stream().filter(d -> "BEGINNER".equals(editionOf(d))).findFirst()
                .orElse(docs.get(0)).getTitle();
    }
}
