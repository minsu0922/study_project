package project.study.study_project.admin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.admin.audit.AdminAuditLog;
import project.study.study_project.admin.audit.AdminAuditLogRepository;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.quiz.dto.AdminProblemDetail;
import project.study.study_project.quiz.dto.AdminProblemRequest;
import project.study.study_project.revision.RevisionItem;
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.quiz.service.AdminProblemService;
import project.study.study_project.admin.service.AdminUsageService;
import project.study.study_project.admin.dto.AdminUsageDay;
import project.study.study_project.document.service.DocumentService;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 관리 쪽 셋 — 처리 기록(V35), 수정 이력(V36), 이용 추이. */
@SpringBootTest(properties = {"ratelimit.enabled=false", "admin.audit.enabled=true"})
@AutoConfigureMockMvc
@Transactional
@org.springframework.test.context.event.RecordApplicationEvents
class AdminAuditAndRevisionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private org.springframework.test.context.event.ApplicationEvents events;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private AdminAuditLogRepository auditLogRepository;
    @Autowired
    private AdminProblemService adminProblemService;
    @Autowired
    private AdminDocumentService adminDocumentService;
    @Autowired
    private DocumentService documentService;
    @Autowired
    private AdminUsageService adminUsageService;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    /* ── 처리 기록 ── */

    @Test
    @DisplayName("관리 API의 쓰기 요청이 성공하면 누가 무엇을 했는지 남는다")
    void successfulAdminWriteIsLogged() throws Exception {
        User admin = fixtures.userWithoutNickname(Role.ADMIN);
        Problem problem = fixtures.problem();
        long before = auditLogRepository.count();

        mockMvc.perform(post("/api/admin/problems/" + problem.getId() + "/hide")
                        .header("Authorization", fixtures.bearer(admin)))
                .andExpect(status().isOk());

        assertThat(auditLogRepository.count()).isEqualTo(before + 1);
        AdminAuditLog log = latestLog();
        assertThat(log.getActorId()).isEqualTo(admin.getId());
        assertThat(log.getActorUsername()).isEqualTo(admin.getUsername());
        assertThat(log.getMethod()).isEqualTo("POST");
        assertThat(log.getPattern()).isEqualTo("/api/admin/problems/{id}/hide");
        assertThat(log.getPath()).isEqualTo("/api/admin/problems/" + problem.getId() + "/hide");
    }

    @Test
    @DisplayName("관리자의 조회는 남지 않는다")
    void adminReadsAreNotLogged() throws Exception {
        long before = auditLogRepository.count();

        mockMvc.perform(get("/api/admin/problems").header("Authorization", fixtures.bearer(Role.ADMIN)))
                .andExpect(status().isOk());

        assertThat(auditLogRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("실패한 쓰기 요청은 응답 상태와 함께 남는다")
    void failedAdminWriteIsLoggedWithStatus() throws Exception {
        long before = auditLogRepository.count();

        mockMvc.perform(post("/api/admin/problems/-1/hide").header("Authorization", fixtures.bearer(Role.ADMIN)))
                .andExpect(status().isNotFound());

        assertThat(auditLogRepository.count()).isEqualTo(before + 1);
        assertThat(latestLog().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("관리자가 아닌 사람이 관리 API를 부르면 조회든 쓰기든 403으로 남는다")
    void deniedAccessIsLogged() throws Exception {
        User user = fixtures.user(Role.USER);
        long before = auditLogRepository.count();

        mockMvc.perform(post("/api/admin/problems/1/hide").header("Authorization", fixtures.bearer(user)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").header("Authorization", fixtures.bearer(user)))
                .andExpect(status().isForbidden());

        assertThat(auditLogRepository.count()).isEqualTo(before + 2);
        AdminAuditLog log = latestLog();
        assertThat(log.getActorId()).isEqualTo(user.getId());
        assertThat(log.getMethod()).isEqualTo("GET");
        assertThat(log.getPath()).isEqualTo("/api/admin/users");
        assertThat(log.getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("토큰 없이 관리 API를 부른 요청은 남지 않는다 — 401은 누구인지 적을 것이 없다")
    void anonymousAccessIsNotLogged() throws Exception {
        long before = auditLogRepository.count();

        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());

        assertThat(auditLogRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("처리 기록 목록은 이름표가 붙은 한 일을 최신순으로 준다")
    void auditListShowsLabel() throws Exception {
        String admin = fixtures.bearer(Role.ADMIN);
        Problem problem = fixtures.problem();
        mockMvc.perform(post("/api/admin/problems/" + problem.getId() + "/hide").header("Authorization", admin))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/audit-logs").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].action").value("문제 내리기"))
                .andExpect(jsonPath("$.data.content[0].path")
                        .value("/api/admin/problems/" + problem.getId() + "/hide"));
    }

    @Test
    @DisplayName("등록 기록에는 새로 만든 번호가 남고, 등록이 아닌 기록에는 남지 않는다")
    void createLogCarriesNewId() throws Exception {
        String admin = fixtures.bearer(Role.ADMIN);
        String body = """
                {"domain":"NETWORK","difficulty":"BEGINNER","type":"OX","title":"등록 기록 테스트",
                 "question":"TCP는 연결 지향이다.","answer":"O","explanation":"해설","choices":[],"documentSlug":null}
                """;

        String response = mockMvc.perform(post("/api/admin/problems").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long createdId = Long.valueOf(response.replaceAll("(?s).*?\"id\":(\\d+).*", "$1"));

        assertThat(latestLog().getCreatedId()).isEqualTo(createdId);

        mockMvc.perform(post("/api/admin/problems/" + createdId + "/hide").header("Authorization", admin))
                .andExpect(status().isOk());

        assertThat(latestLog().getCreatedId()).isNull();
        mockMvc.perform(get("/api/admin/audit-logs").header("Authorization", admin))
                .andExpect(jsonPath("$.data.content[1].action").value("문제 등록"))
                .andExpect(jsonPath("$.data.content[1].createdId").value(createdId));
    }

    /* ── 수정 이력 ── */

    @Test
    @DisplayName("문제를 고치면 고치기 전 모습이 남고, 그 모습으로 되돌릴 수 있다")
    void problemRevisionCanBeRestored() {
        Long id = adminProblemService.create(mcRequest("옛 제목", "옛 지문입니다.", "옛 정답")).id();

        adminProblemService.update(id, mcRequest("새 제목", "새 지문입니다.", "새 정답"));

        List<RevisionItem> revisions = adminProblemService.revisions(id);
        assertThat(revisions).hasSize(1);
        assertThat(revisions.get(0).title()).isEqualTo("옛 제목");

        AdminProblemDetail restored = adminProblemService.restore(id, revisions.get(0).id());

        assertThat(restored.title()).isEqualTo("옛 제목");
        assertThat(restored.question()).isEqualTo("옛 지문입니다.");
        assertThat(restored.choices()).filteredOn(AdminProblemDetail.ChoiceDetail::correct)
                .extracting(AdminProblemDetail.ChoiceDetail::text).containsExactly("옛 정답");
        // 되돌린 것도 수정이라, 되돌리기 전의 "새 제목"이 이력 맨 위에 남는다
        assertThat(adminProblemService.revisions(id)).extracting(RevisionItem::title)
                .containsExactly("새 제목", "옛 제목");
    }

    /** 풀이 기록은 고른 보기를 번호로 적는다. 번호가 바뀌면 예전에 무엇을 골랐는지 잃는다(SR #233). */
    @Test
    @DisplayName("문제를 고쳐도 남는 보기는 번호가 그대로고, 지운 보기만 사라진다")
    void updateKeepsChoiceIds() {
        Long id = adminProblemService.create(choicesRequest(
                choice(null, "가", true), choice(null, "나", false), choice(null, "다", false))).id();
        flushAndClear();
        Long a = choiceId(id, "가");
        Long b = choiceId(id, "나");
        Long c = choiceId(id, "다");

        // 순서를 바꾸고, 「가」는 글을 고치고, 「나」는 지우고, 「라」를 더한다
        adminProblemService.update(id, choicesRequest(
                choice(c, "다", false), choice(a, "가 고침", true), choice(null, "라", false)));
        flushAndClear();

        List<AdminProblemDetail.ChoiceDetail> edited = adminProblemService.getProblem(id).choices();
        assertThat(edited).extracting(AdminProblemDetail.ChoiceDetail::text).containsExactly("다", "가 고침", "라");
        assertThat(edited).extracting(AdminProblemDetail.ChoiceDetail::id).startsWith(c, a).doesNotContain(b);

        // 되돌리면 남아 있던 보기는 제 번호로, 지워진 「나」는 새 번호로 돌아온다
        adminProblemService.restore(id, adminProblemService.revisions(id).get(0).id());
        flushAndClear();

        assertThat(choiceId(id, "가")).isEqualTo(a);
        assertThat(choiceId(id, "다")).isEqualTo(c);
        assertThat(adminProblemService.getProblem(id).choices())
                .extracting(AdminProblemDetail.ChoiceDetail::text).containsExactly("가", "나", "다");
    }

    @Test
    @DisplayName("보기 번호를 안 보내면 글이 똑같은 보기의 번호를 쓰고, 남의 문제 번호는 무시한다")
    void updateWithoutChoiceIdsMatchesByText() {
        Long other = adminProblemService.create(choicesRequest(
                choice(null, "남의 정답", true), choice(null, "남의 오답", false))).id();
        Long id = adminProblemService.create(choicesRequest(
                choice(null, "가", true), choice(null, "나", false))).id();
        flushAndClear();
        Long a = choiceId(id, "가");
        Long foreign = choiceId(other, "남의 오답");

        adminProblemService.update(id, choicesRequest(
                choice(foreign, "새 오답", false), choice(null, "가", true)));
        flushAndClear();

        assertThat(choiceId(id, "가")).isEqualTo(a);
        assertThat(choiceId(id, "새 오답")).isNotEqualTo(foreign);
        assertThat(choiceId(other, "남의 오답")).isEqualTo(foreign);
    }

    /** 수정 폼은 근거 문서를 보내지 않는다. 그래도 연결이 남아야 한다. */
    @Test
    @DisplayName("근거 문서를 안 보내고 고치거나 되돌려도 연결이 남고, 빈 문자열을 보내면 끊긴다")
    void updateWithoutDocumentSlugKeepsLink() {
        Long id = adminProblemService.create(slugRequest("osi-7-layer")).id();

        adminProblemService.update(id, slugRequest(null));
        flushAndClear();
        assertThat(documentSlugOf(id)).isEqualTo("osi-7-layer");

        adminProblemService.restore(id, adminProblemService.revisions(id).get(0).id());
        flushAndClear();
        assertThat(documentSlugOf(id)).isEqualTo("osi-7-layer");

        adminProblemService.update(id, slugRequest(""));
        flushAndClear();
        assertThat(documentSlugOf(id)).isNull();
    }

    private String documentSlugOf(Long problemId) {
        return entityManager.find(Problem.class, problemId).getDocumentSlug();
    }

    private AdminProblemRequest slugRequest(String documentSlug) {
        return new AdminProblemRequest(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.OX,
                "근거 문서", "근거 문서 연결을 지키는 지문입니다.", "O", "해설", List.of(), documentSlug);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private Long choiceId(Long problemId, String text) {
        return adminProblemService.getProblem(problemId).choices().stream()
                .filter(c -> c.text().equals(text)).findFirst().orElseThrow().id();
    }

    private static AdminProblemRequest.ChoiceItem choice(Long id, String text, boolean correct) {
        return new AdminProblemRequest.ChoiceItem(text, correct, null, null, id);
    }

    private AdminProblemRequest choicesRequest(AdminProblemRequest.ChoiceItem... choices) {
        return new AdminProblemRequest(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE,
                "보기 번호", "보기 번호를 지키는 지문입니다.", null, "해설", List.of(choices), null);
    }

    @Test
    @DisplayName("다른 문제의 이력으로는 되돌릴 수 없다")
    void revisionOfAnotherProblemIsRejected() {
        Long a = adminProblemService.create(mcRequest("가", "가 지문입니다.", "가 정답")).id();
        Long b = adminProblemService.create(mcRequest("나", "나 지문입니다.", "나 정답")).id();
        adminProblemService.update(a, mcRequest("가2", "가 지문 둘입니다.", "가 정답"));
        Long revisionOfA = adminProblemService.revisions(a).get(0).id();

        assertThatThrownBy(() -> adminProblemService.restore(b, revisionOfA))
                .isInstanceOf(BusinessException.class);
        assertThat(adminProblemService.getProblem(b).title()).isEqualTo("나");
    }

    @Test
    @DisplayName("문서를 고치면 옛 본문이 남고, 되돌리면 독자에게도 옛 본문이 나온다")
    void documentRevisionCanBeRestored() {
        String slug = "revision-test-" + UUID.randomUUID().toString().substring(0, 8);
        Long id = adminDocumentService.create(docRequest(slug, "옛 본문이다.")).id();
        adminDocumentService.update(id, docRequest(slug, "새 본문이다."));
        assertThat(documentService.getDocument(slug).contentMd()).isEqualTo("새 본문이다.");

        Long revisionId = adminDocumentService.revisions(id).get(0).id();
        adminDocumentService.restore(id, revisionId);

        assertThat(documentService.getDocument(slug).contentMd())
                .as("되돌리기도 캐시를 비워야 한다 — 안 비우면 독자는 10분 동안 되돌리기 전 본문을 읽는다")
                .isEqualTo("옛 본문이다.");
    }

    /* ── 이용 추이 ── */

    @Test
    @DisplayName("이용 추이는 날 수만큼 오고, 오늘 가입과 제출이 오늘 칸에 잡힌다")
    void usageTrendCountsToday() {
        AdminUsageDay before = today(adminUsageService.trend(7));
        Problem problem = fixtures.problem();
        fixtures.solver(problem);   // 가입 1 + 제출 1

        List<AdminUsageDay> days = adminUsageService.trend(7);

        assertThat(days).hasSize(7);
        AdminUsageDay after = today(days);
        assertThat(after.date()).isEqualTo(LocalDate.now());
        assertThat(after.signups()).isEqualTo(before.signups() + 1);
        assertThat(after.submissions()).isEqualTo(before.submissions() + 1);
        assertThat(after.activeUsers()).isEqualTo(before.activeUsers() + 1);
    }

    /* ── 도우미 ── */

    private AdminUsageDay today(List<AdminUsageDay> days) {
        return days.get(days.size() - 1);
    }

    private AdminAuditLog latestLog() {
        return auditLogRepository.findAll().stream()
                .max((x, y) -> Long.compare(x.getId(), y.getId())).orElseThrow();
    }

    private AdminProblemRequest mcRequest(String title, String question, String correct) {
        return new AdminProblemRequest(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE,
                title, question, null, "해설",
                List.of(new AdminProblemRequest.ChoiceItem(correct, true),
                        new AdminProblemRequest.ChoiceItem("오답", false, "틀린 이유")),
                null);
    }

    @Test
    @DisplayName("문서를 고치거나 되돌리면 배치 파일을 맞추라는 사건이 옛 slug와 함께 나간다")
    void documentEditPublishesContentChanged() {
        String slug = "revision-event-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        Long id = adminDocumentService.create(docRequest(slug, "옛 본문이다.")).id();
        events.clear();

        adminDocumentService.update(id, docRequest(slug + "-renamed", "새 본문이다."));

        assertThat(events.stream(project.study.study_project.global.event.DocumentContentChanged.class))
                .containsExactly(new project.study.study_project.global.event.DocumentContentChanged(
                        slug, slug + "-renamed", "수정 이력 테스트 문서", "새 본문이다."));
    }

    private AdminDocumentRequest docRequest(String slug, String contentMd) {
        return new AdminDocumentRequest(TestDomains.DATABASE, "수정 이력 테스트 문서", slug, contentMd,
                null, List.of("revision"));
    }
}
