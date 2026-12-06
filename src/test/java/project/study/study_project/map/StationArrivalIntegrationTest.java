package project.study.study_project.map;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.dto.StationArrival;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 채점 응답의 도착 소식. 기록 자체는 StationLightIntegrationTest가 본다. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@Transactional
class StationArrivalIntegrationTest {

    private static final DomainCode LINE = TestDomains.LANGUAGE_RUNTIME;
    private static final String ADVANCED_BODY = "본문\n\n## 어떤 때 통하지 않는가\n\n내용";

    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private ProblemRepository problemRepository;
    @Autowired
    private QuizService quizService;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    private User me;
    private int order = 1000;

    @BeforeEach
    void setUp() {
        me = fixtures.user(Role.USER);
        jdbc.update("update document set hidden = true where domain = ?", LINE.value());
    }

    @Test
    @DisplayName("마지막 문제가 아니거나 틀리면 소식이 없다")
    void noNewsBeforeTheEnd() {
        Document d = doc(topic("역"), "본문");
        Problem first = problem(d);
        Problem last = problem(d);

        assertThat(submit(first, "O")).isNull();
        assertThat(submit(last, "X")).isNull();
    }

    @Test
    @DisplayName("두 편인 역은 반 켜짐 다음 켜짐을 알리고 첫 역을 켜면 레벨이 오른다")
    void halfThenFull() {
        TopicQueueItem t = topic("쿠키");
        Problem b = problem(doc(t, "본문"));
        Problem a = problem(doc(t, ADVANCED_BODY));

        StationArrival half = submit(b, "O");
        assertThat(half.light()).isEqualTo("HALF");
        assertThat(half.stationId()).isEqualTo(t.getId());
        assertThat(half.stationName()).isEqualTo("쿠키");
        assertThat(half.lineCode()).isEqualTo(LINE.value());
        assertThat(half.clearedEdition()).isEqualTo("BEGINNER");
        assertThat(half.lineLit()).isZero();
        assertThat(half.level()).isEqualTo("APPRENTICE");
        assertThat(half.levelUp()).isFalse();
        assertThat(half.nextLevelAt()).isEqualTo(1);

        StationArrival full = submit(a, "O");
        assertThat(full.light()).isEqualTo("FULL");
        assertThat(full.clearedEdition()).isEqualTo("ADVANCED");
        assertThat(full.lineLit()).isEqualTo(1);
        assertThat(full.lineTotal()).isEqualTo(1);
        assertThat(full.litCount()).isEqualTo(1);
        assertThat(full.level()).isEqualTo("ASSISTANT");
        assertThat(full.levelUp()).isTrue();
        assertThat(full.next()).isNull();
    }

    @Test
    @DisplayName("개념편도 한 편으로 센다 — 개념편을 마치면 반 켜지고, 세 편을 다 마쳐야 켜진다")
    void conceptEditionIsOneOfThree() {
        TopicQueueItem t = topic("데드락");
        Document beginner = doc(t, "본문");
        Document concept = Document.create(t.getDomain(), "글", beginner.getSlug() + "-concept", "## 개념 정의\n\n내용",
                null, Set.of());
        concept.linkTopic(t.getId());
        Problem c = problem(documentRepository.saveAndFlush(concept));
        Problem b = problem(beginner);
        Problem a = problem(doc(t, ADVANCED_BODY));

        StationArrival half = submit(c, "O");
        assertThat(half.light()).isEqualTo("HALF");
        assertThat(half.clearedEdition()).isEqualTo("CONCEPT");
        assertThat(submit(b, "O").light()).isEqualTo("HALF");
        assertThat(submit(a, "O").light()).isEqualTo("FULL");
    }

    @Test
    @DisplayName("켜진 역의 문제를 다시 맞히거나 새 편을 마쳐도 소식이 없다")
    void litStationHasNoNews() {
        TopicQueueItem t = topic("쿠키");
        Problem p = problem(doc(t, "본문"));
        submit(p, "O");

        assertThat(submit(p, "O")).isNull();
        assertThat(submit(problem(doc(t, ADVANCED_BODY)), "O")).isNull();
    }

    @Test
    @DisplayName("지난 편이 함께 기록돼도 방금 푼 문제의 역만 알린다")
    void onlyTheSubmittedStationIsAnnounced() {
        fixtures.solve(me, problem(doc(topic("옛 역"), "본문")));
        em.flush();
        Document other = doc(topic("지금 역"), "본문");
        Problem now = problem(other);
        Problem rest = problem(other);

        assertThat(submit(now, "O")).isNull();   // 옛 역은 조용히 켜진다

        StationArrival arrival = submit(rest, "O");
        assertThat(arrival.stationName()).isEqualTo("지금 역");
        assertThat(arrival.litCount()).isEqualTo(2);
        assertThat(arrival.levelUp()).isFalse();
    }

    @Test
    @DisplayName("다음 역은 노선 순서로 찾고 끝이면 앞에서 찾는다. 문제가 없는 역은 건너뛴다")
    void nextStationFollowsLine() {
        Problem first = problem(doc(topic("첫 역"), "본문"));
        Problem second = problem(doc(topic("둘째 역"), "본문"));
        doc(topic("문제 없는 역"), "본문");
        TopicQueueItem last = topic("끝 역");
        Document lastBeginner = doc(last, "본문");
        problem(doc(last, ADVANCED_BODY));
        problem(lastBeginner);

        StationArrival a = submit(second, "O");
        assertThat(a.next().name()).isEqualTo("끝 역");
        assertThat(a.next().slug()).isEqualTo(lastBeginner.getSlug());
        assertThat(a.lineTotal()).isEqualTo(3);

        Problem end = problem(doc(topic("새 끝 역"), "본문"));
        assertThat(submit(end, "O").next().name()).isEqualTo("첫 역");
        assertThat(submit(first, "O").next().name()).isEqualTo("끝 역");
    }

    @Test
    @DisplayName("긴 노선을 다 켜면 목도리를 알리고 다섯 번째 역에서 기관사가 된다")
    void lineClearAndDriver() {
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            problems.add(problem(doc(topic("역 " + i), "본문")));
        }
        for (Problem p : problems.subList(0, 4)) {
            StationArrival a = submit(p, "O");
            assertThat(a.lineCleared()).isFalse();
            assertThat(a.scarf()).isEmpty();
        }
        StationArrival fifth = submit(problems.get(4), "O");
        assertThat(fifth.lineCleared()).isTrue();
        assertThat(fifth.scarf()).containsExactly(fifth.colorNo());
        assertThat(fifth.level()).isEqualTo("DRIVER");
        assertThat(fifth.levelUp()).isTrue();
        assertThat(fifth.nextLevelAt()).isEqualTo(15);
    }

    @Test
    @DisplayName("기록을 남기지 않는 채점에는 소식이 없다")
    void checkHasNoNews() {
        Problem p = problem(doc(topic("역"), "본문"));
        assertThat(quizService.check(p.getId(), "O").arrival()).isNull();
    }

    private StationArrival submit(Problem p, String answer) {
        StationArrival arrival = quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), answer)).arrival();
        em.flush();
        em.clear();
        return arrival;
    }

    private TopicQueueItem topic(String text) {
        return topicRepository.save(TopicQueueItem.fresh(LINE, text, null, order++));
    }

    private Document doc(TopicQueueItem topic, String body) {
        Document d = Document.create(topic.getDomain(), "글", "doc-" + UUID.randomUUID(), body, null, Set.of());
        d.linkTopic(topic.getId());
        return documentRepository.saveAndFlush(d);
    }

    private Problem problem(Document doc) {
        return problemRepository.saveAndFlush(Problem.create(doc.getDomain(), Difficulty.BEGINNER, ProblemType.OX,
                null, "지문 " + UUID.randomUUID(), "O", "해설", doc.getSlug()));
    }
}
