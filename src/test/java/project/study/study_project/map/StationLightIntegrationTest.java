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
import project.study.study_project.map.domain.DocumentClear;
import project.study.study_project.map.domain.LineClear;
import project.study.study_project.map.repository.DocumentClearRepository;
import project.study.study_project.map.repository.LineClearRepository;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.dto.WithdrawRequest;
import project.study.study_project.user.service.AccountService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 역에 불 켜기 — 정답 제출이 남기는 기록. 화면과 응답은 다른 테스트가 본다. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@Transactional
class StationLightIntegrationTest {

    /** 다른 테스트가 남긴 글과 섞이지 않게 노선을 다 켜는 테스트는 이 분야만 쓰고 남은 글을 숨긴다 */
    private static final DomainCode LINE = TestDomains.LANGUAGE_RUNTIME;

    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private TopicQueueItemRepository topicRepository;
    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private ProblemRepository problemRepository;
    @Autowired
    private DocumentClearRepository clearRepository;
    @Autowired
    private LineClearRepository lineClearRepository;
    @Autowired
    private QuizService quizService;
    @Autowired
    private AccountService accountService;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    private User me;

    @BeforeEach
    void setUp() {
        me = fixtures.user(Role.USER);
        jdbc.update("update document set hidden = true where domain = ?", LINE.value());
    }

    @Test
    @DisplayName("편의 마지막 문제를 맞혀야 기록된다. 틀린 답으로는 기록되지 않는다")
    void recordsWhenLastProblemIsCorrect() {
        Document d = doc(topic(TestDomains.NETWORK));
        Problem first = problem(d);
        Problem last = problem(d);

        correct(first);
        wrong(last);
        assertThat(clears()).isEmpty();

        correct(last);
        assertThat(clears()).singleElement().satisfies(c -> {
            assertThat(c.getDocumentId()).isEqualTo(d.getId());
            assertThat(c.getStationLitAt()).isNotNull();   // 한 편뿐인 역은 바로 켜진다
        });
    }

    @Test
    @DisplayName("두 편인 역은 반, 전부 차례로 켜지고 역 하나에 한 줄만 켜진 때가 찍힌다")
    void twoEditionsLightInTwoSteps() {
        TopicQueueItem t = topic(TestDomains.NETWORK);
        Document beginner = doc(t);
        Document advanced = doc(t);
        Problem b = problem(beginner);
        Problem a = problem(advanced);

        correct(a);   // 심화편을 먼저 마쳐도 된다
        assertThat(clears()).singleElement().satisfies(c -> assertThat(c.getStationLitAt()).isNull());
        assertThat(litCount()).isZero();

        correct(b);
        assertThat(clears()).hasSize(2);
        assertThat(litCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("문제가 없는 편은 세지 않는다")
    void editionWithoutProblemsIsIgnored() {
        TopicQueueItem t = topic(TestDomains.NETWORK);
        Document withProblem = doc(t);
        doc(t);
        correct(problem(withProblem));

        assertThat(litCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("켜진 역에 문제나 편이 늘어도 꺼지지 않고 다시 마쳐도 두 번 세지 않는다")
    void litStationStaysLit() {
        TopicQueueItem t = topic(TestDomains.NETWORK);
        Document d = doc(t);
        Problem p = problem(d);
        correct(p);

        Problem added = problem(d);
        correct(p);
        correct(added);
        correct(problem(doc(t)));

        assertThat(litCount()).isEqualTo(1);
        assertThat(clears()).hasSize(2);
    }

    @Test
    @DisplayName("예전에 다 맞힌 편은 다른 문제를 맞힐 때 처음 맞힌 날짜로 기록된다")
    void oldProgressIsRecordedWithItsOwnDate() {
        Document old = doc(topic(TestDomains.NETWORK));
        Problem p1 = problem(old);
        Problem p2 = problem(old);
        fixtures.solve(me, p1);
        fixtures.solve(me, p2);
        em.flush();
        submittedAt(p1, LocalDateTime.of(2026, 10, 1, 9, 0));
        submittedAt(p2, LocalDateTime.of(2026, 10, 3, 9, 0));

        Document other = doc(topic(TestDomains.NETWORK));
        Problem now = problem(other);
        problem(other);
        correct(now);

        assertThat(clears()).singleElement().satisfies(c -> {
            assertThat(c.getDocumentId()).isEqualTo(old.getId());
            assertThat(c.getClearedAt()).isEqualTo(LocalDateTime.of(2026, 10, 3, 9, 0));
            assertThat(c.getStationLitAt()).isEqualTo(c.getClearedAt());
        });
    }

    @Test
    @DisplayName("못 맞힌 문제를 숨겨 다 맞힌 셈이 된 편도 다음 정답에서 기록된다")
    void hidingTheRestCompletesTheEdition() {
        Document d = doc(topic(TestDomains.NETWORK));
        Problem solved = problem(d);
        Problem rest = problem(d);
        correct(solved);
        rest.hide();
        em.flush();

        Document other = doc(topic(TestDomains.NETWORK));
        Problem now = problem(other);
        problem(other);
        correct(now);

        assertThat(clears()).singleElement().satisfies(c -> assertThat(c.getDocumentId()).isEqualTo(d.getId()));
    }

    @Test
    @DisplayName("문서를 지워도 켠 역의 수는 줄지 않는다")
    void deletingDocumentKeepsCount() {
        Document d = doc(topic(TestDomains.NETWORK));
        correct(problem(d));
        em.flush();
        jdbc.update("delete from document where id = ?", d.getId());
        em.clear();

        assertThat(litCount()).isEqualTo(1);
        // 지워진 문서의 줄이 남은 채로도 다음 역이 켜진다
        correct(problem(doc(topic(TestDomains.NETWORK))));
        assertThat(litCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("탈퇴하면 기록이 지워진다")
    void withdrawDeletesRecords() {
        correct(problem(doc(topic(TestDomains.NETWORK))));
        em.flush();
        accountService.withdraw(me.getId(), new WithdrawRequest(TestFixtures.PASSWORD), false);

        assertThat(jdbc.queryForObject("select count(*) from document_clear where user_id = ?",
                Integer.class, me.getId())).isZero();
    }

    @Test
    @DisplayName("노선의 켤 수 있는 역이 다섯 이상이고 다 켜지면 노선 기록이 남는다")
    void clearsLongLine() {
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            problems.add(problem(doc(topic(LINE))));
        }
        topic(LINE);                 // 준비 중인 역
        doc(topic(LINE));            // 문제가 없는 역
        problems.subList(0, 4).forEach(this::correct);
        assertThat(lines()).isEmpty();

        correct(problems.get(4));
        assertThat(lines()).singleElement().satisfies(l -> assertThat(l.getDomain()).isEqualTo(LINE));

        // 새 역이 생겨도 기록은 그대로다
        Problem added = problem(doc(topic(LINE)));
        correct(added);
        assertThat(lines()).hasSize(1);
    }

    @Test
    @DisplayName("켤 수 있는 역이 다섯보다 적은 노선은 다 켜도 노선 기록이 없다")
    void shortLineIsNotCleared() {
        for (int i = 0; i < 4; i++) {
            correct(problem(doc(topic(LINE))));
        }
        assertThat(litCount()).isEqualTo(4);
        assertThat(lines()).isEmpty();
    }

    private void submittedAt(Problem p, LocalDateTime at) {
        jdbc.update("update submission set submitted_at = ? where user_id = ? and problem_id = ?",
                at, me.getId(), p.getId());
    }

    private void correct(Problem p) {
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "O"));
    }

    private void wrong(Problem p) {
        quizService.submit(me.getId(), new QuizSubmitRequest(p.getId(), "X"));
    }

    private List<DocumentClear> clears() {
        em.flush();
        em.clear();
        return clearRepository.findAllByUserId(me.getId());
    }

    private List<LineClear> lines() {
        return lineClearRepository.findAllByUserIdOrderByClearedAtAscIdAsc(me.getId());
    }

    private long litCount() {
        return clearRepository.countByUserIdAndStationLitAtIsNotNull(me.getId());
    }

    private TopicQueueItem topic(DomainCode domain) {
        return topicRepository.save(TopicQueueItem.fresh(domain, "주제 " + UUID.randomUUID(), null, 1000));
    }

    private Document doc(TopicQueueItem topic) {
        Document d = Document.create(topic.getDomain(), "글", "doc-" + UUID.randomUUID(), "본문", null, Set.of());
        d.linkTopic(topic.getId());
        return documentRepository.saveAndFlush(d);
    }

    private Problem problem(Document doc) {
        return problemRepository.saveAndFlush(Problem.create(doc.getDomain(), Difficulty.BEGINNER, ProblemType.OX,
                null, "지문 " + UUID.randomUUID(), "O", "해설", doc.getSlug()));
    }
}
