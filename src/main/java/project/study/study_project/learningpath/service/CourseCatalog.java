package project.study.study_project.learningpath.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.domainsetting.support.DomainEntry;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.domain.LearningPath;
import project.study.study_project.learningpath.domain.LearningPathStep;
import project.study.study_project.learningpath.domain.PathKey;
import project.study.study_project.learningpath.repository.LearningPathRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.DocumentRow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 코스 목록을 만든다 — 관리자 코스(저장됨) + 분야별 코스·자바 코드 코스(규칙으로 만듦). 설계는 docs/26.
 *
 * <p>자동 코스를 저장하지 않는 이유: 문서가 새로 공개되면 그 분야 코스에 저절로 붙어야 한다.
 * 저장해 두면 공개할 때마다 코스를 고치는 길이 하나 더 생기고, 빠뜨리면 조용히 어긋난다.
 * 공개 문서가 수십 편이라 요청마다 다시 만들어도 싸다.
 */
@Service
@RequiredArgsConstructor
public class CourseCatalog {

    /** 코드 문제 코스는 지금 자바뿐이다(problem.code_language). 다른 언어가 생기면 여기 더한다 */
    static final String CODE_LANGUAGE = "java";

    private final LearningPathRepository pathRepository;
    private final LearningPathStatsRepository statsRepository;
    private final DomainCatalog domainCatalog;
    private final project.study.study_project.llm.repository.TopicQueueItemRepository topicRepository;
    private final project.study.study_project.document.repository.DocumentRepository documentRepository;

    /** 사용자에게 보이는 코스 전부 — 관리자 코스, 분야별 코스(분야 순서), 코드 코스 순. 단계 없는 코스는 뺀다 */
    @Transactional(readOnly = true)
    public List<Course> all() {
        List<DocumentRow> docs = statsRepository.findPublicDocuments();
        Set<String> publicSlugs = docs.stream().map(DocumentRow::getSlug).collect(Collectors.toSet());
        Map<String, String> publicTitles = titlesOf(docs);
        Set<String> trimmed = trimmedSlugs();

        List<Course> courses = new ArrayList<>();
        for (LearningPath p : pathRepository.findPublished()) {
            customCourse(p, publicTitles, trimmed).ifPresent(courses::add);
        }
        Map<DomainCode, List<DocumentRow>> byDomain = docs.stream()
                .collect(Collectors.groupingBy(DocumentRow::getDomain, LinkedHashMap::new, Collectors.toList()));
        for (DomainEntry d : domainCatalog.all()) {
            List<DocumentRow> mine = byDomain.get(d.code());
            if (mine != null) courses.add(domainCourse(d.code(), d.displayName(), mine, publicSlugs, trimmed));
        }
        codeCourse().ifPresent(courses::add);
        return courses;
    }

    /**
     * 키 하나로 코스를 찾는다. 없는 분야·비공개 관리자 코스·단계 없는 코스는 빈 값이다.
     * 관리자 코스는 {@code includeUnpublished}면 비공개도 준다(관리 콘솔의 미리 보기).
     */
    @Transactional(readOnly = true)
    public Optional<Course> find(PathKey key, boolean includeUnpublished) {
        return switch (key.kind()) {
            case CUSTOM -> pathRepository.findById(key.customId())
                    .filter(p -> includeUnpublished || p.isPublished())
                    .flatMap(p -> customCourse(p, titlesOf(statsRepository.findPublicDocuments()), trimmedSlugs()));
            case DOMAIN -> {
                DomainCode code = DomainCode.of(key.value());
                if (!domainCatalog.exists(code)) yield Optional.empty();
                List<DocumentRow> docs = statsRepository.findPublicDocuments();
                List<DocumentRow> mine = docs.stream().filter(d -> d.getDomain().equals(code)).toList();
                Set<String> slugs = docs.stream().map(DocumentRow::getSlug).collect(Collectors.toSet());
                yield mine.isEmpty() ? Optional.empty()
                        : Optional.of(domainCourse(code, domainCatalog.displayName(code), mine, slugs, trimmedSlugs()));
            }
            case CODE -> CODE_LANGUAGE.equals(key.value()) ? codeCourse() : Optional.empty();
        };
    }

    // 같은 클래스 안의 호출이라 위 find의 @Transactional은 프록시를 거치지 않는다. 여기에도 붙여 둔다
    @Transactional(readOnly = true)
    public Optional<Course> find(PathKey key) {
        return find(key, false);
    }

    private static Map<String, String> titlesOf(List<DocumentRow> docs) {
        return docs.stream().collect(Collectors.toMap(DocumentRow::getSlug, DocumentRow::getTitle, (a, b) -> a));
    }

    /**
     * 관리자 코스 — 정한 순서대로. 숨긴 문서의 단계는 건너뛰고 번호를 다시 매긴다.
     * 다른 편도 담는 코스는 단계 문서 자리에 그 주제의 공개된 편을 개념편·입문편·심화편 순으로 넣는다.
     */
    private Optional<Course> customCourse(LearningPath p, Map<String, String> publicTitles, Set<String> trimmed) {
        Set<String> publicSlugs = publicTitles.keySet();
        List<Course.Step> steps = new ArrayList<>();
        Set<String> added = new java.util.HashSet<>();
        for (LearningPathStep s : p.getSteps()) {
            var d = s.getDocument();
            if (d.isHidden()) continue;
            List<String> slugs = new ArrayList<>(List.of(d.getSlug()));
            if (p.isAllEditions()) {
                DocumentEditions.otherEditionsOf(d.getSlug()).stream().filter(publicSlugs::contains).forEach(slugs::add);
                slugs.sort(Comparator.comparingInt(CourseCatalog::editionRank));
            }
            for (String slug : slugs) {
                if (!added.add(slug)) continue;
                String title = slug.equals(d.getSlug()) ? d.getTitle() : publicTitles.get(slug);
                steps.add(Course.Step.document(steps.size() + 1, title, DocumentEditions.labelIfEditioned(slug, publicSlugs, trimmed), slug));
            }
        }
        return steps.isEmpty() ? Optional.empty()
                : Optional.of(new Course(PathKey.custom(p.getId()), p.getTitle(), p.getDescription(), steps));
    }

    /**
     * 분야별 코스 — 사람이 순번을 정한 문서(V44)가 순번대로 앞에 선다. 나머지는 기본 규칙으로 뒤에 붙는다.
     * 기본 규칙: 주제마다 개념편·입문편·심화편 순, 주제끼리는 노선도의 역 순서. 역이 없는 주제는 뒤에, 먼저 만든 문서가 앞.
     */
    static Course domainCourse(DomainCode domain, String name, List<DocumentRow> docs, Set<String> publicSlugs,
                               Set<String> trimmed) {
        List<Course.Step> steps = new ArrayList<>();
        for (DocumentRow d : orderedForDomain(docs)) {
            steps.add(Course.Step.document(steps.size() + 1, d.getTitle(), DocumentEditions.labelIfEditioned(d.getSlug(), publicSlugs, trimmed), d.getSlug()));
        }
        String description = name + " 개념 문서 " + steps.size() + "편을 주제마다 쉬운 편부터 차례로 읽고 풀어요.";
        return new Course(PathKey.domain(domain.value()), name + " 코스", description, steps);
    }

    /**
     * 분야 코스의 문서 순서. 관리 콘솔도 같은 순서를 보여 줘야 해서 따로 뺐다(AdminLearningPathService).
     *
     * @param docs 한 분야의 문서, id 오름차순
     */
    static <T extends DocumentRow> List<T> orderedForDomain(List<T> docs) {
        Map<String, List<T>> byTopic = new LinkedHashMap<>();
        for (T d : docs) {
            String base = DocumentEditions.baseSlugOf(d.getSlug());
            byTopic.computeIfAbsent(base == null ? d.getSlug() : base, k -> new ArrayList<>()).add(d);
        }
        // 안정 정렬이라 역 순서가 같거나 없는 주제끼리는 먼저 만든 순서가 남는다
        List<List<T>> topics = byTopic.values().stream()
                .sorted(Comparator.comparing((List<T> t) -> stationOrderOf(t) == null)
                        .thenComparing(t -> stationOrderOf(t) == null ? 0 : stationOrderOf(t)))
                .toList();
        List<T> byDefault = new ArrayList<>();
        for (List<T> topic : topics) {
            topic.stream()
                    .sorted(Comparator.comparingInt((T d) -> editionRank(d.getSlug())))
                    .forEach(byDefault::add);
        }
        // 안정 정렬이라 순번 없는 문서끼리는 위 기본 순서가 그대로 남는다
        return byDefault.stream()
                .sorted(Comparator.comparing((T d) -> d.getSeq() == null)
                        .thenComparing(d -> d.getSeq() == null ? 0 : d.getSeq()))
                .toList();
    }

    /** 주제의 역 순서 — 편마다 역 연결이 빠졌을 수 있어 붙은 편 하나에서 읽는다 */
    private static <T extends DocumentRow> Integer stationOrderOf(List<T> topic) {
        return topic.stream().map(DocumentRow::getStationOrder).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    /** 한 주제 안 읽는 순서 — 개념편, 입문편, 심화편 */
    private static int editionRank(String slug) {
        return DocumentEditions.isConcept(slug) ? 0 : DocumentEditions.isAdvanced(slug) ? 2 : 1;
    }

    /**
     * 자바 코드 코스 —코드 주제 하나가 단계 하나이고, 자바 코드 노선의 역 하나다(설계 2026-12-02-station-admin-code-line).
     * 문제가 있는 주제만 대기열 순서로 세우고, 주제가 없는 코드 문제는 맨 끝 단계에 모은다.
     */
    private Optional<Course> codeCourse() {
        Map<Long, Long> counts = new java.util.HashMap<>();
        statsRepository.countCodeProblemsByTopic(CODE_LANGUAGE).forEach(r -> counts.put(r.getTopicId(), r.getCnt()));
        List<Course.Step> steps = new ArrayList<>();
        for (var t : topicRepository.findAllByKindOrderBySortOrderAsc(project.study.study_project.llm.domain.TopicKind.CODE)) {
            if (counts.getOrDefault(t.getId(), 0L) > 0) steps.add(Course.Step.code(steps.size() + 1, t.getId(), t.getTopic()));
        }
        if (counts.getOrDefault(null, 0L) > 0) {
            steps.add(Course.Step.code(steps.size() + 1, null, "그 밖의 코드 문제"));
        }
        return steps.isEmpty() ? Optional.empty() : Optional.of(new Course(PathKey.code(CODE_LANGUAGE),
                "자바 코드 문제", "코드를 읽고 실행 결과·빈칸·오류 지점을 맞혀요. 단계 하나가 자바 코드 노선의 역 하나예요.", steps));
    }

    /** 대기열에서 편을 끈 주제의 문서 — 짝이 없어도 편 이름을 단다(SR #425) */
    private Set<String> trimmedSlugs() {
        return Set.copyOf(documentRepository.findAllSlugsOfTrimmedTopics());
    }
}
