package project.study.study_project.learningpath.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.DocumentRow;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** 분야별 코스의 단계 순서 규칙 — 쿼리 없이 순수하게 본다. */
class CourseCatalogTest {

    private static final DomainCode NETWORK = DomainCode.of("NETWORK");

    @Test
    @DisplayName("주제마다 입문편 다음 심화편, 주제끼리는 먼저 만든 문서가 앞이다")
    void ordersTopicsByFirstCreatedAndBeginnerFirst() {
        // id 순: tcp 심화편이 입문편보다 먼저 만들어진 경우까지 섞는다
        List<DocumentRow> docs = List.of(
                row(1, "tcp-advanced", "TCP"),
                row(2, "dns", "DNS"),
                row(3, "tcp", "TCP"),
                row(4, "http", "HTTP"),
                row(5, "http-advanced", "HTTP"));
        Set<String> slugs = docs.stream().map(DocumentRow::getSlug).collect(Collectors.toSet());

        Course course = CourseCatalog.domainCourse(NETWORK, "네트워크", docs, slugs, Set.of());

        assertThat(course.key().toString()).isEqualTo("domain:NETWORK");
        assertThat(course.title()).isEqualTo("네트워크 코스");
        assertThat(course.steps()).extracting(Course.Step::seq, Course.Step::documentSlug, Course.Step::edition)
                .containsExactly(
                        tuple(1, "tcp", "입문편"),
                        tuple(2, "tcp-advanced", "심화편"),
                        tuple(3, "dns", null),          // 짝이 없으면 편 이름을 달지 않는다
                        tuple(4, "http", "입문편"),
                        tuple(5, "http-advanced", "심화편"));
    }

    @Test
    @DisplayName("순번을 정한 문서가 순번대로 앞에 서고, 나머지는 기본 규칙으로 뒤에 붙는다")
    void manualOrderComesFirstThenDefault() {
        List<DocumentRow> docs = List.of(
                row(1, "tcp", "TCP", null),
                row(2, "tcp-advanced", "TCP", 3),
                row(3, "dns", "DNS", null),
                row(4, "http", "HTTP", 1),
                row(5, "udp", "UDP", 2),
                row(6, "new-doc", "새 문서", null));   // 나중에 공개된 문서 — 손대지 않아도 뒤에 붙는다

        assertThat(CourseCatalog.orderedForDomain(docs)).extracting(DocumentRow::getSlug)
                .containsExactly("http", "udp", "tcp-advanced", "tcp", "dns", "new-doc");
    }

    @Test
    @DisplayName("개념편은 입문편 앞 단계로 서고, 개념편만 있는 주제도 한 편짜리 단계로 선다")
    void conceptEditionComesBeforeBeginner() {
        List<DocumentRow> docs = List.of(row(1, "tcp-advanced", "TCP"), row(2, "tcp", "TCP"), row(3, "tcp-concept", "TCP"),
                row(4, "udp-concept", "UDP"));
        Set<String> slugs = docs.stream().map(DocumentRow::getSlug).collect(Collectors.toSet());

        assertThat(CourseCatalog.domainCourse(NETWORK, "네트워크", docs, slugs, Set.of()).steps())
                .extracting(Course.Step::documentSlug, Course.Step::edition)
                .containsExactly(tuple("tcp-concept", "개념편"), tuple("tcp", "입문편"), tuple("tcp-advanced", "심화편"),
                        tuple("udp-concept", null));   // 짝이 없으면 편 이름을 달지 않는다
        assertThat(NextReadService.topicOf("tcp-concept")).isEqualTo("tcp");
    }

    @Test
    @DisplayName("대기열에서 편을 끈 주제의 입문편은 짝이 없어도 「입문편」을 단다")
    void trimmedTopicBeginnerIsLabelled() {
        List<DocumentRow> docs = List.of(row(1, "filter", "필터"), row(2, "dns", "DNS"));
        Set<String> slugs = docs.stream().map(DocumentRow::getSlug).collect(Collectors.toSet());

        assertThat(CourseCatalog.domainCourse(NETWORK, "네트워크", docs, slugs, Set.of("filter")).steps())
                .extracting(Course.Step::documentSlug, Course.Step::edition)
                .containsExactly(tuple("filter", "입문편"), tuple("dns", null));
    }

    @Test
    @DisplayName("주제끼리는 노선도의 역 순서를 따르고, 역이 없는 주제는 뒤에 먼저 만든 순으로 붙는다")
    void ordersTopicsByStationOrder() {
        List<DocumentRow> docs = List.of(
                row(1, "dns", "DNS", null, 200),
                row(2, "orphan", "역 없음", null, null),
                row(3, "udp", "UDP", null, 170),
                row(4, "dns-advanced", "DNS", null, null),   // 역 연결이 빠진 편도 같은 주제 자리에 선다
                row(5, "packet", "패킷", null, 130));

        assertThat(CourseCatalog.orderedForDomain(docs)).extracting(DocumentRow::getSlug)
                .containsExactly("packet", "udp", "dns", "dns-advanced", "orphan");
    }

    private static DocumentRow row(long id, String slug, String title) {
        return row(id, slug, title, null);
    }

    private static DocumentRow row(long id, String slug, String title, Integer seq) {
        return row(id, slug, title, seq, null);
    }

    private static DocumentRow row(long id, String slug, String title, Integer seq, Integer stationOrder) {
        return new DocumentRow() {
            public Long getId() { return id; }
            public DomainCode getDomain() { return NETWORK; }
            public String getSlug() { return slug; }
            public String getTitle() { return title; }
            public Integer getSeq() { return seq; }
            public Integer getStationOrder() { return stationOrder; }
        };
    }
}
