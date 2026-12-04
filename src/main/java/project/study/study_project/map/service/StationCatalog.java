package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.DocRow;
import project.study.study_project.map.repository.MapQueryRepository.DocText;
import project.study.study_project.map.repository.MapQueryRepository.LooseDocRow;
import project.study.study_project.map.repository.MapQueryRepository.TopicRow;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 주제와 문서를 역으로 묶는다. 노선도와 불 켜기가 같은 묶음을 쓴다. 쿼리는 세 번이고 역 수와 상관없다. */
@Component
@RequiredArgsConstructor
class StationCatalog {

    private final MapQueryRepository mapRepository;
    private final DomainCatalog domainCatalog;
    private final TopicQueueItemRepository topicRepository;

    /** 켜진 분야의 역. 분야는 등록부 순서, 역은 대기열 순서다. 부르는 쪽의 트랜잭션 안에서 읽는다 */
    Map<DomainCode, List<Station>> load() {
        List<DomainCode> domains = domainCatalog.enabled();
        Map<DomainCode, List<Station>> byDomain = new LinkedHashMap<>();
        if (domains.isEmpty()) {
            return byDomain;
        }
        domains.forEach(d -> byDomain.put(d, new ArrayList<>()));

        List<TopicRow> topics = mapRepository.conceptTopics(domains);
        List<Long> topicIds = topics.stream().map(TopicRow::getId).toList();
        // 개념편은 역에 싣지 않는다 — 불 켜는 기준은 입문편·심화편이다(설계 2026-12-03). 개념편은 문서 화면에서 오간다
        List<DocRow> docs = (topicIds.isEmpty() ? List.<DocRow>of() : mapRepository.linkedDocuments(topicIds,
                ClaudeDocumentGenerator.FAILURE_MODE_SECTION, ClaudeDocumentGenerator.LEGACY_FAILURE_MODE_SECTION))
                .stream().filter(d -> !DocumentEditions.isConcept(d.getSlug())).toList();
        List<LooseDocRow> loose = mapRepository.looseDocuments(domains,
                ClaudeDocumentGenerator.FAILURE_MODE_SECTION, ClaudeDocumentGenerator.LEGACY_FAILURE_MODE_SECTION)
                .stream().filter(d -> !DocumentEditions.isConcept(d.getSlug())).toList();

        Map<Long, List<DocRow>> docsByTopic = docs.stream().collect(Collectors.groupingBy(DocRow::getTopicId));
        for (TopicRow t : topics) {
            List<DocRow> mine = docsByTopic.getOrDefault(t.getId(), List.of());
            byDomain.get(t.getDomain()).add(new Station(t.getId(), t.getDomain(),
                    mine.isEmpty() ? StationNames.shorten(t.getTopic()) : titleOf(mine),
                    StationNames.of(t.getShortName(), t.getTopic()),
                    StationNames.description(t.getTopic()), docsOf(mine)));
        }
        // 주제 없는 문서는 노선 끝에 선다. 주제를 대신 만들어 넣으면 배치가 그 주제로 글을 또 쓴다
        for (List<LooseDocRow> pair : pairs(loose)) {
            LooseDocRow first = pair.get(0);
            String title = titleOf(pair);
            byDomain.get(first.getDomain()).add(new Station(-first.getId(), first.getDomain(), title,
                    StationNames.ofTitle(title), null, docsOf(pair)));
        }
        byDomain.values().removeIf(List::isEmpty);
        return byDomain;
    }

    /** 자바 코드 노선의 역 — 켜진 분야의 코드 주제, 대기열 순서. 짧은 이름이 있으면 설명 자리에 주제 문장을 둔다. 없으면 같은 문장이 두 번 보인다 */
    List<Station> loadCode() {
        List<DomainCode> enabled = domainCatalog.enabled();
        return topicRepository.findAllByKindOrderBySortOrderAsc(TopicKind.CODE).stream()
                .filter(t -> enabled.contains(t.getDomain()))
                .map(t -> new Station(t.getId(), t.getDomain(), t.getTopic(), StationNames.of(t.getShortName(), t.getTopic()),
                        t.getShortName() == null ? null : t.getTopic(), List.of(), true))
                .toList();
    }

    /** 입문편과 심화편을 한 역으로 묶는다. 짝은 슬러그로 찾는다(DocumentEditions) */
    private static Collection<List<LooseDocRow>> pairs(List<LooseDocRow> docs) {
        return docs.stream().collect(Collectors.groupingBy(d -> {
            String slug = d.getSlug();
            return slug.endsWith(DocumentEditions.ADVANCED_SUFFIX)
                    ? slug.substring(0, slug.length() - DocumentEditions.ADVANCED_SUFFIX.length()) : slug;
        }, LinkedHashMap::new, Collectors.toList())).values();
    }

    private static List<Station.Doc> docsOf(List<? extends DocText> rows) {
        return rows.stream().map(d -> new Station.Doc(d.getId(), d.getSlug(), d.getTitle(), d.getAdvanced())).toList();
    }

    /** 입문편 제목, 없으면 첫 문서 제목 */
    private static <T extends DocText> String titleOf(List<T> docs) {
        return docs.stream().filter(d -> !d.getAdvanced()).findFirst().orElse(docs.get(0)).getTitle();
    }
}
