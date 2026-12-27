package project.study.study_project.llm.service;

import project.study.study_project.llm.support.JsonMappers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import project.study.study_project.TestDomains;
import project.study.study_project.quiz.dto.AdminProblemDetail;
import project.study.study_project.quiz.dto.AdminProblemRequest;
import project.study.study_project.quiz.service.AdminProblemService;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.client.GeneratedProblemItem;
import project.study.study_project.llm.client.ProblemGenerator;
import project.study.study_project.llm.client.ProblemReview;
import project.study.study_project.llm.client.ProblemReviewer;
import org.springframework.beans.factory.ObjectProvider;
import project.study.study_project.llm.client.QuestionKind;
import project.study.study_project.llm.client.RejectionNote;
import project.study.study_project.llm.client.SourceDocument;
import project.study.study_project.llm.domain.DraftStatus;
import project.study.study_project.llm.domain.RejectType;
import project.study.study_project.llm.domain.GeneratedProblemDraft;
import project.study.study_project.llm.dto.LlmDocumentGenerateRequest;
import project.study.study_project.llm.dto.LlmGenerateRequest;
import project.study.study_project.llm.repository.GeneratedProblemDraftRepository;
import project.study.study_project.quiz.repository.ProblemRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * LLM 문제 생성 서비스 단위 테스트 — docs/13의 핵심 규칙을 검증한다:
 * 부족 칸 선택, 중복 회피 목록 구성, 규약 위반 항목 스킵, 승인 변환, 상태 전이.
 *
 * <p><b>Claude를 부르지 않는다</b>: {@link ProblemGenerator}가 인터페이스인 이유가 이 테스트다.
 * 실제 API는 돈이 들고 응답이 매번 달라 단정(assert)이 불가능하므로, 정해진 문제를 돌려주는
 * 가짜(FakeGenerator)를 주입해 <b>서비스 로직만</b> 검증한다. Claude 호출 자체의 동작은
 * 수동 실행(관리자 버튼)으로 확인한다 — 외부 API의 실계약 검증을 단위 테스트로 흉내 내지 않는다.
 */
@ExtendWith(MockitoExtension.class)
class LlmProblemServiceTest {

    @Mock
    private GeneratedProblemDraftRepository draftRepository;
    @Mock
    private ProblemRepository problemRepository;
    @Mock
    private AdminProblemService adminProblemService;
    /** 등록 문서를 근거로 삼는 셋째 입구용 — 그 경로를 검증하는 테스트만 stub한다. */
    @Mock
    private DocumentRepository documentRepository;

    private FakeGenerator fakeGenerator;
    private LlmProblemService service;
    /** 생성 직후 검수(REVIEW 순위 4). 검수 경로를 보는 테스트만 쓰고, 나머지는 요청에서 끈다 */
    private FakeReviewer fakeReviewer;
    private ObjectProvider<ProblemReviewer> reviewers;

    /** 정해진 지적을 돌려주거나 던지는 가짜 검수기. 받은 인자를 기록한다 */
    static class FakeReviewer implements ProblemReviewer {
        List<ProblemReview.Finding> toReturn = List.of();
        /** 검수가 고쳐 돌려줄 문제. null이면 받은 그대로 */
        List<GeneratedProblemItem> problemsToReturn;
        RuntimeException toThrow;
        int calls;
        SourceDocument calledSource;
        /** 검수 직전에 할 일. 저장이 먼저 끝났는지 볼 때 쓴다 */
        Runnable beforeReview = () -> { };

        @Override
        public Reviewed review(List<GeneratedProblemItem> problems, SourceDocument source,
                               List<project.study.study_project.llm.client.FactCheckFinding> facts) {
            calls++;
            calledSource = source;
            beforeReview.run();
            if (toThrow != null) {
                throw toThrow;
            }
            return new Reviewed(problemsToReturn == null ? problems : problemsToReturn, toReturn);
        }
    }

    /** 정해진 결과를 돌려주고 호출 인자를 기록하는 가짜 생성기 — Mockito mock보다 인자 검증이 읽기 쉽다. */
    static class FakeGenerator implements ProblemGenerator {
        List<GeneratedProblemItem> toReturn = List.of();
        DomainCode calledDomain;
        Difficulty calledDifficulty;
        ProblemType calledType;
        List<String> calledAvoid;
        List<RejectionNote> calledRejectionNotes;
        /** 2단계에서 추가된 근거 문서 인자. 관리자 즉시 생성 경로는 항상 null이어야 한다. */
        project.study.study_project.llm.client.SourceDocument calledSourceDocument;
        /** 2026-08-25에 추가된 형태 지목. 요청에 없으면 null이어야 한다(모델이 고름). */
        QuestionKind calledRequestedKind;

        @Override
        public List<GeneratedProblemItem> generate(DomainCode domain, Difficulty difficulty, ProblemType type,
                                                   int count, List<String> avoidQuestions,
                                                   List<RejectionNote> rejectionNotes,
                                                   project.study.study_project.llm.client.SourceDocument sourceDocument,
                                                   QuestionKind requestedKind,
                                                   project.study.study_project.llm.support.TypeMix mix) {
            this.calledDomain = domain;
            this.calledDifficulty = difficulty;
            this.calledType = type;
            this.calledAvoid = avoidQuestions;
            this.calledRejectionNotes = rejectionNotes;
            this.calledSourceDocument = sourceDocument;
            this.calledRequestedKind = requestedKind;
            return toReturn;
        }
    }

    /** 기본 후보 도메인 — 대부분의 테스트는 도메인을 명시하므로 값 자체는 중요하지 않다. */
    private static final List<DomainCode> DEFAULT_BATCH_DOMAINS =
            List.of(TestDomains.NETWORK, TestDomains.OS, TestDomains.DATABASE, TestDomains.BACKEND_FRAMEWORK);

    @BeforeEach
    void setUp() {
        fakeGenerator = new FakeGenerator();
        fakeReviewer = new FakeReviewer();
        @SuppressWarnings("unchecked")
        ObjectProvider<ProblemReviewer> provider = mock(ObjectProvider.class);
        lenient().when(provider.getObject()).thenAnswer(inv -> fakeReviewer);
        reviewers = provider;
        service = newService(DEFAULT_BATCH_DOMAINS);
        // saveAll은 받은 것을 그대로 돌려준다 — 저장 결과 검증은 인자 캡처로 한다
        lenient().when(draftRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(problemRepository.findQuestionTextsByDomain(any(), any())).thenReturn(List.of());
        lenient().when(draftRepository.findPendingQuestionsByDomain(any())).thenReturn(List.of());
        // 대기 초안 집계는 기본 "없음" — 필요한 테스트만 덮어쓴다
        lenient().when(draftRepository.countPendingGroupByDomainAndDifficulty()).thenReturn(List.of());
        // 거절 사례도 기본 "없음" — 되먹이기를 검증하는 테스트만 덮어쓴다
        lenient().when(draftRepository.findRecentRejectionNotes(any())).thenReturn(List.of());
    }

    /**
     * 후보 도메인만 바꿔 서비스를 다시 만드는 헬퍼 — batch-domains 동작 검증용.
     *
     * <p>Task 7(2026-09-21) 전에는 이 목록을 생성자 인자로 그대로 넘겼다. 지금은 서비스가
     * {@link DomainSettingService}를 참조로 들고 있다가 호출 때마다 {@code batchDomains()}를
     * 다시 읽으므로, 테스트도 같은 모양으로 맞춘다 — 목록을 넘기는 자리만 바뀌었을 뿐 그
     * 목록이 하는 일(부족 칸 자동 선택의 후보 제한)은 그대로다.
     */
    private LlmProblemService newService(List<DomainCode> batchDomains) {
        DomainSettingService domainSettingService = mock(DomainSettingService.class);
        // lenient: 도메인을 직접 지정하는 테스트(explicitDomainIgnoresBatchDomainFilter 등)는
        // 이 값을 아예 읽지 않아 stubbing이 "쓰이지 않음"으로 잡힐 수 있다.
        lenient().when(domainSettingService.batchDomains()).thenReturn(batchDomains);
        // 5번 작업: generate/generateFromDocument가 저장 전에 exists()로 분야 등록 여부를 본다.
        // Mockito mock의 기본 boolean 반환값은 false라, stub 없이 두면 이 파일의 모든 생성
        // 테스트가 원래 검증하려던 것과 무관하게 DOMAIN_003으로 실패한다. 이 클래스는 "등록된
        // 분야로 생성했을 때의 동작"을 보는 자리이고, "등록 안 된 분야는 400"은 컨트롤러를 거치는
        // DomainRegistryWritePathIntegrationTest가 따로 본다 — 그래서 여기서는 늘 true로 둔다.
        lenient().when(domainSettingService.exists(any())).thenReturn(true);
        // ObjectMapper는 실물 사용 — JSON 직렬화가 이 서비스의 실제 책임이라 가짜로 대체하면 검증이 빈다
        // reportService는 null — 이 테스트가 보는 것은 거절 사례 쪽 되먹임이다. 제보가 섞이는
        // 경로는 ProblemReportFeedbackTest가 진짜 DB로 따로 본다(합류 지점이 여기라는 것까지).
        return new LlmProblemService(fakeGenerator, draftRepository, problemRepository,
                adminProblemService, documentRepository, null, JsonMappers.STRICT, event -> { },
                "test-model", domainSettingService, reviewers);
    }

    /** 거절 사례 조회 결과 행 — 인터페이스 프로젝션을 테스트에서 record로 흉내 낸다. */
    private record NoteRow(String q, String r, RejectType t) implements GeneratedProblemDraftRepository.RejectionNoteView {
        NoteRow(String q, String r) {
            this(q, r, null);
        }
        @Override public String getQuestion() { return q; }
        @Override public String getReason() { return r; }
        @Override public RejectType getType() { return t; }
    }

    /** GROUP BY 집계 결과 행 — 인터페이스 프로젝션을 테스트에서 record로 흉내 낸다. */
    private record CountRow(DomainCode d, Difficulty diff, long c) implements ProblemRepository.DomainDifficultyCount {
        @Override public DomainCode getDomain() { return d; }
        @Override public Difficulty getDifficulty() { return diff; }
        @Override public long getCnt() { return c; }
    }

    private static GeneratedProblemItem mcItem(String question, int correctIndex) {
        return new GeneratedProblemItem(question, "", "해설입니다.", List.of(
                new GeneratedProblemItem.GeneratedChoice("보기1", correctIndex == 0),
                new GeneratedProblemItem.GeneratedChoice("보기2", correctIndex == 1),
                new GeneratedProblemItem.GeneratedChoice("보기3", correctIndex == 2),
                new GeneratedProblemItem.GeneratedChoice("보기4", correctIndex == 3)));
    }

    /**
     * 업로드 문서 기반 생성 — 2026-08-18 신설.
     *
     * <p>이 경로는 <b>기존 경로를 재사용해 만든 것</b>이라 새로 검증할 로직이 적다. 대신
     * 재사용하면서 어긋나기 쉬운 세 가지를 못 박는다: ① 칸을 자동으로 고르지 않는가,
     * ② 근거 문서가 그대로 생성기까지 가는가, ③ 중복 회피·거절 되먹임이 빠지지 않았는가.
     */
    /** REVIEW 2026-11-01 순위 4 — 문서로 만든 객관식을 생성 직후 배치와 같은 검수기로 본다. */
    @Nested
    @DisplayName("관리 화면 생성 직후 AI 검수")
    class ReviewAfterGenerate {

        private final SourceDocument uploaded = new SourceDocument(
                "uploaded", "운영 가이드", "# 운영 가이드\n\n본문이다.", SourceDocument.Kind.UPLOADED);

        private LlmDocumentGenerateRequest request(ProblemType type, Boolean aiReview) {
            return new LlmDocumentGenerateRequest(TestDomains.NETWORK, Difficulty.BEGINNER, type, 2,
                    null, null, null, aiReview);
        }

        @Test
        @DisplayName("요청이 검수를 끄지 않았으면 근거 문서와 함께 검수하고 지적을 질문에 짝지어 적는다")
        void reviewsAndAttachesFindings() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0), mcItem("문제2", 1));
            fakeReviewer.toReturn = List.of(new ProblemReview.Finding(1, ProblemReview.FindingType.ANSWER_MISMATCH, "정답이 다르다"));

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, null), uploaded));

            assertThat(fakeReviewer.calls).isEqualTo(1);
            assertThat(fakeReviewer.calledSource).isSameAs(uploaded);
            assertThat(saved).extracting(GeneratedProblemDraft::getQuestion).containsExactly("문제1", "문제2");
            assertThat(saved.get(0).getAiFindingsJson()).isEqualTo("[]");
            assertThat(saved.get(1).getAiFindingsJson()).contains("ANSWER_MISMATCH").contains("정답이 다르다");
        }

        @Test
        @DisplayName("초안을 먼저 저장하고 검수한다 — 검수 중 앱이 꺼져도 요금을 낸 생성 결과가 남는다")
        void savesBeforeReview() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));
            fakeReviewer.beforeReview = () -> org.mockito.Mockito.verify(draftRepository).saveAll(any());

            service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, null), uploaded);

            assertThat(fakeReviewer.calls).isEqualTo(1);
        }

        @Test
        @DisplayName("체크박스를 끄면 검수하지 않고 지적 칸을 비운다(검수 안 함)")
        void skipsWhenTurnedOff() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, false), uploaded));

            assertThat(fakeReviewer.calls).isZero();
            assertThat(saved.get(0).getAiFindingsJson()).isNull();
        }

        @Test
        @DisplayName("객관식이 아니면 검수하지 않는다 — 검수기가 보기 넷을 가리고 푸는 객관식 전용이다")
        void skipsNonMultipleChoice() {
            fakeGenerator.toReturn = List.of(new GeneratedProblemItem("정답은?", "TCP", "해설입니다.", List.of()));

            service.generateFromDocument(request(ProblemType.SHORT_ANSWER, null), uploaded);

            assertThat(fakeReviewer.calls).isZero();
        }

        @Test
        @DisplayName("검수가 실패해도 초안은 지적 없이 저장한다 — 요금을 낸 생성 결과를 버리지 않는다")
        void keepsDraftsWhenReviewFails() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));
            fakeReviewer.toThrow = new IllegalStateException("API 오류");

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, true), uploaded));

            assertThat(saved).hasSize(1);
            assertThat(saved.get(0).getAiFindingsJson()).isNull();
        }

        @Test
        @DisplayName("관리 화면 생성은 AI가 고친 해설과 오답 설명으로 초안을 고친다")
        void appliesRewrittenExplanation() {
            GeneratedProblemItem original = mcItem("문제1", 0);
            fakeGenerator.toReturn = List.of(original);
            List<GeneratedProblemItem.GeneratedChoice> choices = new java.util.ArrayList<>(original.choices());
            choices.set(1, new GeneratedProblemItem.GeneratedChoice("보기2", false, "고친 오답 설명입니다"));
            fakeReviewer.problemsToReturn = List.of(new GeneratedProblemItem("문제1", "", "고친 해설입니다.", choices));
            fakeReviewer.toReturn = List.of(new ProblemReview.Finding(0, ProblemReview.FindingType.EXPLANATION_REWRITTEN,
                    "AI가 해설을 고쳐 넣었습니다", "옛 해설:\n해설입니다."));

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, null), uploaded));

            assertThat(saved.get(0).getExplanation()).isEqualTo("고친 해설입니다.");
            assertThat(saved.get(0).getChoicesJson()).contains("고친 오답 설명입니다");
            assertThat(saved.get(0).getAiFindingsJson()).contains("EXPLANATION_REWRITTEN");
        }

        @Test
        @DisplayName("질문이 같은 두 문제도 목록 위치로 짝지어 고친다")
        void matchesDraftsByPosition() {
            fakeGenerator.toReturn = List.of(mcItem("같은 질문", 0), mcItem("같은 질문", 1));
            fakeReviewer.problemsToReturn = List.of(mcItem("같은 질문", 0),
                    new GeneratedProblemItem("같은 질문", "", "둘째만 고친 해설", mcItem("같은 질문", 1).choices()));

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, null), uploaded));

            assertThat(saved).extracting(GeneratedProblemDraft::getExplanation)
                    .containsExactly("해설입니다.", "둘째만 고친 해설");
        }

        @Test
        @DisplayName("규약 위반으로 버린 문제가 있어도 고친 해설은 제 초안에 들어간다")
        void alignsDespiteDroppedProblems() {
            GeneratedProblemItem dropped = new GeneratedProblemItem("", "", "해설입니다.", mcItem("x", 0).choices());
            fakeGenerator.toReturn = List.of(dropped, mcItem("남은 문제", 0));
            fakeReviewer.problemsToReturn = List.of(dropped,
                    new GeneratedProblemItem("남은 문제", "", "남은 문제의 고친 해설", mcItem("남은 문제", 0).choices()));

            List<GeneratedProblemDraft> saved = savedDrafts(() ->
                    service.generateFromDocument(request(ProblemType.MULTIPLE_CHOICE, null), uploaded));

            assertThat(saved).extracting(GeneratedProblemDraft::getQuestion).containsExactly("남은 문제");
            assertThat(saved.get(0).getExplanation()).isEqualTo("남은 문제의 고친 해설");
        }

        /** 마지막으로 저장한 초안 목록. 지적은 첫 저장 뒤에 적고 다시 저장한다 */
        @SuppressWarnings("unchecked")
        private List<GeneratedProblemDraft> savedDrafts(Runnable action) {
            action.run();
            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
            org.mockito.Mockito.verify(draftRepository, org.mockito.Mockito.atLeastOnce()).saveAll(captor.capture());
            return captor.getValue();
        }
    }

    @Nested
    @DisplayName("업로드 문서 기반 생성")
    class GenerateFromUpload {

        private final SourceDocument uploaded = new SourceDocument(
                "uploaded", "사내 카프카 운영 가이드", "# 사내 카프카 운영 가이드\n\n본문이다.",
                SourceDocument.Kind.UPLOADED);

        /**
         * <b>칸 자동 선택을 타면 안 된다.</b> {@code generate}는 비어 있으면 "가장 부족한 칸"을
         * 채우는데, 그 규칙이 여기까지 새어 들어오면 올린 문서와 무관한 분야로 문제가 나온다.
         * 조용한 실패다 — 문제는 정상적으로 생성되고, 분야가 틀렸다는 건 사람이 읽어야 안다.
         */
        @Test
        @DisplayName("요청에 준 분야·난이도를 그대로 쓴다 — 부족 칸 자동 선택을 타면 안 된다")
        void usesGivenCellWithoutAutoPicking() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.ADVANCED, ProblemType.MULTIPLE_CHOICE, 3, null, null, null, false), uploaded);

            assertThat(fakeGenerator.calledDomain).isEqualTo(TestDomains.NETWORK);
            assertThat(fakeGenerator.calledDifficulty).isEqualTo(Difficulty.ADVANCED);
            // 자동 선택을 탔다면 집계를 조회했을 것이다. setUp에서 stub하지 않았으므로
            // 값이 비어 엉뚱한 칸이 나왔을 텐데, 위 단언이 그것까지 함께 막는다.
        }

        @Test
        @DisplayName("올린 문서가 생성기까지 그대로 간다 — 중간에서 잃으면 근거 없이 만들어진다")
        void passesUploadedDocumentToGenerator() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, 1, null, null, null, false), uploaded);

            assertThat(fakeGenerator.calledSourceDocument).isSameAs(uploaded);
            assertThat(fakeGenerator.calledSourceDocument.kind()).isEqualTo(SourceDocument.Kind.UPLOADED);
        }

        /**
         * 근거 문서가 다르다고 "이미 있는 문제와 겹쳐도 된다"가 되지는 않는다 —
         * 학습자에게는 출처와 무관하게 같은 문제 목록이다.
         */
        @Test
        @DisplayName("중복 회피와 거절 되먹임은 기존 경로와 똑같이 실린다")
        void keepsAvoidListAndRejectionFeedback() {
            when(problemRepository.findQuestionTextsByDomain(any(), any())).thenReturn(List.of("이미 있는 문제"));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, 1, null, null, null, false), uploaded);

            assertThat(fakeGenerator.calledAvoid).contains("이미 있는 문제");
            assertThat(fakeGenerator.calledRejectionNotes).isNotNull();
        }

        /**
         * {@code documentSlug}를 비우는 결정을 못 박는다. 올린 파일은 서비스에 등록된 문서가
         * 아니라, slug를 넣으면 학습자 화면의 "개념 문서 읽기"가 <b>존재하지 않는 문서</b>를
         * 가리킨다. 서버가 실재를 확인해 걸러 주긴 하지만 애초에 넣지 않는 쪽이 맞다.
         */
        @Test
        @DisplayName("초안의 근거 문서 slug는 비운다 — 올린 파일은 서비스에 없는 문서다")
        void storesNoDocumentSlug() {
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));
            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);

            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, 1, null, null, null, false), uploaded);

            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).singleElement()
                    .satisfies(d -> assertThat(d.getDocumentSlug()).isNull());
        }

        @Test
        @DisplayName("서술형은 업로드 경로에서도 거부한다 — 자동채점이 안 되는 건 출처와 무관하다")
        void rejectsEssayOnThisPathToo() {
            assertThatThrownBy(() -> service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.ESSAY, 1, null, null, null, false), uploaded))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("자동채점");
        }
    }

    /**
     * 등록 문서 기반 생성 — 2026-08-25 신설(셋째 입구).
     *
     * <p>업로드 경로와 <b>딱 한 군데</b>가 다르다: 초안에 근거 문서 slug가 남는다. 나머지는
     * 전부 같은 코드를 탄다. 그래서 여기서 검증할 것은 그 한 군데와, 그 한 군데를 가르는
     * 판단이 <b>요청이 아니라 문서에서</b> 나오는지다 — 이 둘이 어긋나면 학습자 화면의
     * "개념 문서 읽기"가 조용히 404를 가리키거나 아예 사라진다.
     */
    @Nested
    @DisplayName("등록 문서 기반 생성")
    class GenerateFromRegisteredDocument {

        private static final String SLUG = "tcp-time-wait-2msl";

        /**
         * 저장소가 돌려줄 문서 — 엔티티에 setter가 없어 등록용 정적 팩터리를 그대로 쓴다.
         *
         * <p><b>초급·중급이 캘 절을 둘 다 담는다</b>(2026-09-05). 전에는 {@code ## 무엇인가}
         * 하나뿐이었는데, 그건 초급 절이라 중급으로 부르는 아래 테스트들이 사실 <b>재료 없는
         * 문서로 중급을 뽑는</b> 요청이었다. 아무도 안 재고 있어서 통과했을 뿐이다
         * ({@code DifficultyMaterialRule}이 생기며 드러났다). 입문편이 실제로 갖는 모양에
         * 맞춰 둔다 — 심화편 절({@code ## 언제 깨지는가})은 <b>일부러 넣지 않는다</b>.
         * 그래야 "입문편 + 고급"이 막히는 것을 아래에서 잴 수 있다.
         */
        private Document registered() {
            return Document.create(TestDomains.NETWORK, "TIME_WAIT — 2MSL을 더 기다리는 이유", SLUG,
                    "## 무엇인가\n\n본문이다.\n\n### 왜 이렇게 설계됐는가\n\n그래서 이렇게 했다.\n",
                    null, java.util.Set.of());
        }

        /**
         * <b>이 기능의 존재 이유</b>를 못 박는 테스트다. 등록 문서로 만든 문제는 근거 문서가
         * 서비스 안에 실제로 있으므로, 초안에 slug를 남겨야 학습자가 "개념 문서 읽기"로 갈 수 있다.
         * 업로드 경로를 복사해 만들다 {@code null}을 그대로 물려받기 딱 좋은 자리라 단정으로 막는다.
         */
        @Test
        @DisplayName("초안에 근거 문서 slug를 남긴다 — 등록 문서는 학습자가 찾아갈 곳이 있다")
        void storesDocumentSlug() {
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(registered()));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));
            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);

            SourceDocument source = service.findRegisteredDocument(SLUG);
            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE, 1, null, SLUG, null, false), source);

            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).singleElement()
                    .satisfies(d -> assertThat(d.getDocumentSlug()).isEqualTo(SLUG));
        }

        /**
         * 등록 문서는 우리 프롬프트가 쓴 것이라 {@code ## 무엇인가} 같은 <b>약속된 절이 실제로 있다</b>.
         * {@code UPLOADED}로 잘못 감싸면 프롬프트가 절 이름 대신 역할로 두루뭉술하게 지시하고,
         * 그러면 난이도별 "이 절만 캐라"가 풀려 사흘 치 재료를 하루가 먹어 치운다.
         */
        @Test
        @DisplayName("등록 문서는 GENERATED로 감싼다 — 절 이름을 지목하는 프롬프트가 그래야 작동한다")
        void wrapsAsGeneratedKind() {
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(registered()));

            SourceDocument source = service.findRegisteredDocument(SLUG);

            assertThat(source.kind()).isEqualTo(SourceDocument.Kind.GENERATED);
            assertThat(source.slug()).isEqualTo(SLUG);
            assertThat(source.contentMd()).contains("## 무엇인가");
        }

        /**
         * 화면의 드롭다운은 페이지를 연 시점의 목록이라, 그 사이에 지운 문서를 가리킬 수 있다.
         * 그때 조용히 근거 없이 만들어 버리면 <b>문서 기반인 줄 알았던 문제가 사실은 아니게</b> 된다.
         */
        /**
         * <b>이 인자가 생긴 이유</b>를 못 박는다. 중급에 다섯 형태를 열었는데 실물이 세 번 연속
         * 상황형으로만 나왔다 — 프롬프트에 형태를 나열해 두는 것만으로는 강제력이 없었다.
         * 사람이 고른 값이 생성기까지 그대로 가지 않으면 드롭다운이 장식이 된다.
         */
        @Test
        @DisplayName("요청에 지목한 형태가 생성기까지 그대로 간다 — 중간에서 잃으면 드롭다운이 장식이 된다")
        void passesRequestedKindToGenerator() {
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(registered()));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            SourceDocument source = service.findRegisteredDocument(SLUG);
            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE, 1, null, SLUG,
                    QuestionKind.JUDGMENT, false), source);

            assertThat(fakeGenerator.calledRequestedKind).isEqualTo(QuestionKind.JUDGMENT);
        }

        /** 지목하지 않으면 모델이 고른다 — 4일 주기 배치의 기본 동작을 바꾸지 않는다. */
        @Test
        @DisplayName("형태를 지목하지 않으면 null로 넘어간다 — 배치는 전과 똑같이 돈다")
        void leavesKindToTheModelWhenUnspecified() {
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(registered()));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            SourceDocument source = service.findRegisteredDocument(SLUG);
            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE, 1, null, SLUG,
                    null, false), source);

            assertThat(fakeGenerator.calledRequestedKind).isNull();
        }

        @Test
        @DisplayName("없는 slug면 404로 막는다 — 근거 없이 조용히 만들어지면 안 된다")
        void rejectsUnknownSlug() {
            when(documentRepository.findBySlug("gone")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findRegisteredDocument("gone"))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.DOC_001));
        }

        /**
         * <b>2026-09-05 — 입문편에 고급을 걸면 막는다.</b>
         *
         * <p>배치는 난이도 재료를 원래 봤는데({@code DraftGeneratorCli.findSourceDocument})
         * 이 경로는 유형 재료만 보고 있었다. 그 틈으로 새는 조합이 정확히 <b>입문편 + 고급</b>이다 —
         * 두 편은 제목이 완전히 같고 slug만 {@code -advanced}로 갈려서 드롭다운에서 잘못 고르기가
         * 쉽다. 잘못 고르면 프롬프트가 없는 절({@code ## 언제 깨지는가})을 지목하고, 모델은
         * 멈추지 않고 알아서 다른 절을 판다. 요금을 다 낸 뒤 사람이 읽어야 알아차리는 결함이다.
         *
         * <p><b>모델을 부르기 전에</b> 막혔는지까지 잰다. 부르고 나서 버리면 요금은 이미 나갔다.
         */
        @Test
        @DisplayName("입문편에 고급을 걸면 호출 전에 막는다 — 두 편은 제목이 같아 잘못 고르기 쉽다")
        void rejectsAdvancedOnBeginnerEdition() {
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(registered()));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            SourceDocument source = service.findRegisteredDocument(SLUG);

            assertThatThrownBy(() -> service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.ADVANCED, ProblemType.MULTIPLE_CHOICE, 1, null, SLUG, null, false), source))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.QUIZ_004))
                    .as("무엇을 고쳐야 하는지까지 말해야 문서가 아니라 드롭다운을 고치러 간다")
                    .hasMessageContaining("심화편");

            assertThat(fakeGenerator.calledRequestedKind)
                    .as("호출 전에 막아야 요금이 0이다")
                    .isNull();
            org.mockito.Mockito.verify(draftRepository, org.mockito.Mockito.never()).saveAll(any());
        }

        /**
         * 2026-09-03 이전 문서 15편은 두 편으로 갈리기 전의 <b>한 편짜리</b>라 초급 재료와 고급
         * 재료를 한 문서에 갖고 있다. 그런 문서로 고급을 뽑는 것은 <b>정상</b>이므로 막으면 안 된다 —
         * 판정이 slug의 꼬리가 아니라 절의 존재를 보는 이유다.
         */
        @Test
        @DisplayName("한 편짜리 옛 문서로는 고급도 뽑힌다 — 이름이 아니라 절이 있는지를 본다")
        void allowsAdvancedOnLegacySingleEditionDocument() {
            Document legacy = Document.create(TestDomains.NETWORK, "TIME_WAIT", SLUG,
                    "## 무엇인가\n\n본문이다.\n\n## 언제 깨지는가\n\n이럴 때 깨진다.\n", null, java.util.Set.of());
            when(documentRepository.findBySlug(SLUG)).thenReturn(Optional.of(legacy));
            fakeGenerator.toReturn = List.of(mcItem("문제1", 0));

            SourceDocument source = service.findRegisteredDocument(SLUG);
            service.generateFromDocument(new LlmDocumentGenerateRequest(
                    TestDomains.NETWORK, Difficulty.ADVANCED, ProblemType.MULTIPLE_CHOICE, 1, null, SLUG, null, false), source);

            org.mockito.Mockito.verify(draftRepository).saveAll(any());
        }
    }

    @Nested
    @DisplayName("생성 — 부족 칸 선택과 중복 회피")
    class Generate {

        @Test
        @DisplayName("도메인만 지정하면 그 도메인 안에서 문제가 가장 적은 난이도를 고른다(누락 칸은 0으로 본다)")
        void picksScarcestDifficultyWithinFixedDomain() {
            // BACKEND_FRAMEWORK: 초급 5, 중급 2, 고급은 집계에 없음(=0문제) → 고급이 선택되어야 한다
            when(problemRepository.countGroupByDomainAndDifficulty()).thenReturn(List.of(
                    new CountRow(TestDomains.BACKEND_FRAMEWORK, Difficulty.BEGINNER, 5),
                    new CountRow(TestDomains.BACKEND_FRAMEWORK, Difficulty.INTERMEDIATE, 2)));
            fakeGenerator.toReturn = List.of(mcItem("Spring Bean 스코프 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.BACKEND_FRAMEWORK, null, null, 1));

            assertThat(fakeGenerator.calledDomain).isEqualTo(TestDomains.BACKEND_FRAMEWORK);
            assertThat(fakeGenerator.calledDifficulty).isEqualTo(Difficulty.ADVANCED);
            assertThat(fakeGenerator.calledType).isEqualTo(ProblemType.MULTIPLE_CHOICE); // type 미지정 → 객관식
        }

        @Test
        @DisplayName("중복 회피 목록에는 기존 문제와 검수 대기 초안의 질문이 함께 들어간다")
        void avoidListIncludesProblemsAndPendingDrafts() {
            when(problemRepository.findQuestionTextsByDomain(any(), any())).thenReturn(List.of("기존 문제 질문"));
            when(draftRepository.findPendingQuestionsByDomain(TestDomains.NETWORK)).thenReturn(List.of("대기 초안 질문"));
            fakeGenerator.toReturn = List.of(mcItem("새 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.NETWORK, Difficulty.BEGINNER, null, 1));

            assertThat(fakeGenerator.calledAvoid).containsExactlyInAnyOrder("기존 문제 질문", "대기 초안 질문");
        }

        @Test
        @DisplayName("과거 거절 사례가 생성기로 전달된다 — 검수 결과를 다음 생성에 되먹인다")
        void rejectionNotesAreFedBackToGenerator() {
            when(draftRepository.findRecentRejectionNotes(any())).thenReturn(List.of(
                    new NoteRow("다음 중 옳지 않은 것은?", "부정형 문제라 검수 비용이 크다"),
                    new NoteRow("Redis 기본 포트는?", "단순 암기 확인이라 원리를 묻지 않는다")));
            fakeGenerator.toReturn = List.of(mcItem("새 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.NETWORK, Difficulty.BEGINNER, null, 1));

            assertThat(fakeGenerator.calledRejectionNotes)
                    .extracting(RejectionNote::reason)
                    .containsExactly("부정형 문제라 검수 비용이 크다", "단순 암기 확인이라 원리를 묻지 않는다");
            // 사유만 넘기면 모델이 무엇을 두고 한 말인지 모른다 — 지문도 함께 가야 한다
            assertThat(fakeGenerator.calledRejectionNotes)
                    .extracting(RejectionNote::question)
                    .containsExactly("다음 중 옳지 않은 것은?", "Redis 기본 포트는?");
        }

        @Test
        @DisplayName("거절 이력이 없으면 빈 목록이 전달된다 — 되먹임이 없다고 생성이 막히면 안 된다")
        void emptyRejectionNotesDoNotBlockGeneration() {
            fakeGenerator.toReturn = List.of(mcItem("새 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.NETWORK, Difficulty.BEGINNER, null, 1));

            assertThat(fakeGenerator.calledRejectionNotes).isEmpty();
        }

        @Test
        @DisplayName("검수 대기 초안도 칸 개수에 합산된다 — 검수를 미뤄도 같은 칸만 반복해 뽑지 않는다")
        void pendingDraftsCountTowardCellSize() {
            // NETWORK 정식 문제: 초급 0, 중급 2, 고급 2. 초안만 보면 초급이 제일 비어 보인다.
            when(problemRepository.countGroupByDomainAndDifficulty()).thenReturn(List.of(
                    new CountRow(TestDomains.NETWORK, Difficulty.INTERMEDIATE, 2),
                    new CountRow(TestDomains.NETWORK, Difficulty.ADVANCED, 2)));
            // 그런데 초급에는 이미 검수 대기 초안 5건이 쌓여 있다 → 합산하면 초급이 가장 많은 칸이 된다
            when(draftRepository.countPendingGroupByDomainAndDifficulty()).thenReturn(List.of(
                    new CountRow(TestDomains.NETWORK, Difficulty.BEGINNER, 5)));
            fakeGenerator.toReturn = List.of(mcItem("네트워크 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.NETWORK, null, null, 1));

            // 합산하지 않으면 BEGINNER(0건)가 뽑힌다 — 이 단정이 회귀를 막는다
            assertThat(fakeGenerator.calledDifficulty).isEqualTo(Difficulty.INTERMEDIATE);
        }

        @Test
        @DisplayName("도메인을 지정하지 않으면 batch-domains 후보 안에서만 고른다 — 후보 밖이 더 비어 있어도 뽑지 않는다")
        void autoPickStaysWithinBatchDomains() {
            service = newService(List.of(TestDomains.NETWORK, TestDomains.OS));
            // 후보인 NETWORK·OS는 문제가 꽉 차 있고, 후보가 아닌 INTEGRATED는 집계에 없다(=0건)
            when(problemRepository.countGroupByDomainAndDifficulty()).thenReturn(List.of(
                    new CountRow(TestDomains.NETWORK, Difficulty.BEGINNER, 10),
                    new CountRow(TestDomains.NETWORK, Difficulty.INTERMEDIATE, 10),
                    new CountRow(TestDomains.NETWORK, Difficulty.ADVANCED, 10),
                    new CountRow(TestDomains.OS, Difficulty.BEGINNER, 7),
                    new CountRow(TestDomains.OS, Difficulty.INTERMEDIATE, 10),
                    new CountRow(TestDomains.OS, Difficulty.ADVANCED, 10)));
            fakeGenerator.toReturn = List.of(mcItem("OS 문제", 0));

            service.generate(new LlmGenerateRequest(null, null, null, 1));

            // 가장 비어 있는 칸은 INTEGRATED(0건)지만 후보가 아니므로, 후보 중 최소인 OS×초급이 뽑힌다
            assertThat(fakeGenerator.calledDomain).isEqualTo(TestDomains.OS);
            assertThat(fakeGenerator.calledDifficulty).isEqualTo(Difficulty.BEGINNER);
        }

        @Test
        @DisplayName("도메인을 직접 지정하면 batch-domains 후보 밖이어도 생성한다 — 제한은 자동 선택에만 적용")
        void explicitDomainIgnoresBatchDomainFilter() {
            service = newService(List.of(TestDomains.NETWORK, TestDomains.OS)); // INTEGRATED는 후보가 아님
            fakeGenerator.toReturn = List.of(mcItem("여러 분야를 엮은 문제", 0));

            service.generate(new LlmGenerateRequest(TestDomains.INTEGRATED, Difficulty.BEGINNER, null, 1));

            assertThat(fakeGenerator.calledDomain).isEqualTo(TestDomains.INTEGRATED);
        }

        @Test
        @DisplayName("서술형(ESSAY) 생성 요청은 QUIZ_002로 거부한다")
        void rejectsEssayType() {
            assertThatThrownBy(() -> service.generate(
                    new LlmGenerateRequest(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.ESSAY, 1)))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.QUIZ_002);
        }
    }

    @Nested
    @DisplayName("생성 — 내용 규약 위반 항목 스킵")
    class SkipInvalid {

        @Test
        @DisplayName("객관식인데 정답 보기가 1개가 아니면 그 항목만 건너뛰고 나머지는 저장한다")
        @SuppressWarnings("unchecked")
        void skipsInvalidMultipleChoiceItem() {
            GeneratedProblemItem invalid = new GeneratedProblemItem("정답 2개짜리", "", "해설", List.of(
                    new GeneratedProblemItem.GeneratedChoice("A", true),
                    new GeneratedProblemItem.GeneratedChoice("B", true)));
            fakeGenerator.toReturn = List.of(mcItem("정상 문제", 1), invalid);

            service.generate(new LlmGenerateRequest(TestDomains.OS, Difficulty.BEGINNER, null, 2));

            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).hasSize(1);
            assertThat(captor.getValue().get(0).getQuestion()).isEqualTo("정상 문제");
            // 객관식 answer는 빈 문자열로 와도 저장 규칙(docs/01)대로 null이어야 한다
            assertThat(captor.getValue().get(0).getAnswer()).isNull();
            assertThat(captor.getValue().get(0).getStatus()).isEqualTo(DraftStatus.PENDING);
        }

        @Test
        @DisplayName("OX인데 answer가 없으면 건너뛴다")
        @SuppressWarnings("unchecked")
        void skipsOxWithoutAnswer() {
            fakeGenerator.toReturn = List.of(
                    new GeneratedProblemItem("answer 없는 OX", "", "해설", List.of()),
                    new GeneratedProblemItem("정상 OX", "O", "해설", List.of()));

            service.generate(new LlmGenerateRequest(TestDomains.OS, Difficulty.BEGINNER, ProblemType.OX, 2));

            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).hasSize(1);
            assertThat(captor.getValue().get(0).getQuestion()).isEqualTo("정상 OX");
        }
    }

    /**
     * 목록 제목(V13)이 <b>모델 응답 → 초안</b>까지 끊기지 않는지 본다.
     *
     * <p>이 자리가 조용히 끊기기 쉽다. 필드를 record와 엔티티에 넣고 프롬프트까지 고쳐도,
     * 가운데의 {@code toDraft} 한 줄에서 안 넘기면 <b>아무 오류 없이</b> 제목만 계속 비어 온다.
     * 검수 화면은 "(없음)"이라 적을 뿐이고, 며칠 뒤 목록이 지문 조각으로 찬 것을 보고서야 안다.
     */
    @Nested
    @DisplayName("생성 — 목록 제목 전달")
    class Title {

        @Test
        @DisplayName("모델이 낸 제목이 초안까지 그대로 간다 — 가운데서 끊겨도 오류가 나지 않는다")
        @SuppressWarnings("unchecked")
        void carriesTitleIntoDraft() {
            fakeGenerator.toReturn = List.of(new GeneratedProblemItem(
                    "무엇이 원인인가?", "", "해설입니다.", List.of(
                    new GeneratedProblemItem.GeneratedChoice("보기1", true),
                    new GeneratedProblemItem.GeneratedChoice("보기2", false)),
                    "", "  캐시 스탬피드가 나는 조건  ")); // 앞뒤 공백은 저장 전에 정리되어야 한다

            service.generate(new LlmGenerateRequest(TestDomains.OS, Difficulty.BEGINNER, null, 1));

            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).singleElement()
                    .satisfies(d -> assertThat(d.getTitle()).isEqualTo("캐시 스탬피드가 나는 조건"));
        }

        /**
         * 제목이 없는 것은 <b>버릴 이유가 아니다</b>. 화면이 지문으로 대신하므로 퀴즈는 그대로
         * 성립하고, 검수자가 그 자리에서 한 줄 고치면 된다({@code ProblemItemRule.TITLE_MAX} 주석).
         *
         * <p>빈 문자열이 아니라 {@code null}로 저장되는 것까지 못 박는다 — 둘이 갈리면
         * 백필 대상을 고르는 {@code IS NULL} 조건에 그 행만 걸리지 않는다.
         */
        @Test
        @DisplayName("제목이 없어도 저장한다 — 다만 빈 문자열이 아니라 null이어야 백필에서 찾힌다")
        @SuppressWarnings("unchecked")
        void storesNullWhenTitleIsBlank() {
            fakeGenerator.toReturn = List.of(mcItem("제목 없는 문제", 0)); // 짧은 생성자 → title=""

            service.generate(new LlmGenerateRequest(TestDomains.OS, Difficulty.BEGINNER, null, 1));

            ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
            org.mockito.Mockito.verify(draftRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).singleElement()
                    .satisfies(d -> assertThat(d.getTitle()).isNull());
        }
    }

    @Nested
    @DisplayName("검수 — 승인·거절 상태 전이")
    class Review {

        private GeneratedProblemDraft mcDraft() {
            // 저장 형태 그대로의 초안 — choices JSON은 AdminProblemRequest.ChoiceItem 직렬화 모양
            return GeneratedProblemDraft.pending(
                    TestDomains.BACKEND_FRAMEWORK, Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE,
                    "트랜잭션 전파의 기본값", // title
                    "@Transactional 전파 문제", null, "REQUIRED가 기본값이다.",
                    "[{\"text\":\"REQUIRED\",\"correct\":true},{\"text\":\"REQUIRES_NEW\",\"correct\":false}]", // choicesJson
                    "test-model", "spring-transactional-propagation", // model, documentSlug
                    // 인용 대조 결과는 null — 이 테스트가 보는 것은 승인·거절 상태 전이다
                    QuestionKind.SITUATION, null);
        }

        @Test
        @DisplayName("승인하면 손 등록과 같은 형태(AdminProblemRequest)로 변환해 등록하고, 초안은 APPROVED가 된다")
        void approveConvertsAndRegisters() {
            GeneratedProblemDraft draft = mcDraft();
            when(draftRepository.findById(1L)).thenReturn(Optional.of(draft));
            AdminProblemDetail created = new AdminProblemDetail(99L, TestDomains.BACKEND_FRAMEWORK,
                    Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE, "트랜잭션 전파의 기본값",
                    "@Transactional 전파 문제", null, "REQUIRED가 기본값이다.", LocalDateTime.now(), List.of(), false);
            when(adminProblemService.create(any())).thenReturn(created);

            service.approve(1L);

            // 변환 검증 — 보기 JSON이 ChoiceItem 목록으로 복원되어 넘어가야 한다
            ArgumentCaptor<AdminProblemRequest> captor = ArgumentCaptor.forClass(AdminProblemRequest.class);
            org.mockito.Mockito.verify(adminProblemService).create(captor.capture());
            assertThat(captor.getValue().question()).isEqualTo("@Transactional 전파 문제");
            // 제목이 여기서 끊기면 승인된 문제만 제목 없이 목록에 뜬다(V13). 손 등록과 배치
            // 생성이 같은 문을 통과한다는 원칙이 지켜지려면 이 값도 함께 넘어가야 한다.
            assertThat(captor.getValue().title()).isEqualTo("트랜잭션 전파의 기본값");
            assertThat(captor.getValue().choices()).hasSize(2);
            assertThat(captor.getValue().choices().get(0).correct()).isTrue();

            // 상태 전이 검증 — 등록된 문제 id가 이력으로 남는다
            assertThat(draft.getStatus()).isEqualTo(DraftStatus.APPROVED);
            assertThat(draft.getApprovedProblemId()).isEqualTo(99L);
        }

        @Test
        @DisplayName("이미 처리된 초안을 다시 승인하면 LLM_002 — 승인 버튼 중복 클릭 방어")
        void approveTwiceFails() {
            GeneratedProblemDraft draft = mcDraft();
            draft.reject("먼저 거절됨");
            when(draftRepository.findById(1L)).thenReturn(Optional.of(draft));

            assertThatThrownBy(() -> service.approve(1L))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.LLM_002);
        }

        @Test
        @DisplayName("거절하면 REJECTED + 유형과 사유가 남는다")
        void rejectKeepsReason() {
            GeneratedProblemDraft draft = mcDraft();
            when(draftRepository.findById(2L)).thenReturn(Optional.of(draft));

            service.reject(2L, RejectType.WRONG_ANSWER, "보기 3번이 사실과 다름");

            assertThat(draft.getStatus()).isEqualTo(DraftStatus.REJECTED);
            assertThat(draft.getRejectType()).isEqualTo(RejectType.WRONG_ANSWER);
            assertThat(draft.getRejectReason()).isEqualTo("보기 3번이 사실과 다름");
        }

        @Test
        @DisplayName("유형 없이는 거절하지 않는다 — 글을 비운 거절이 되먹임을 끊던 것을 막는다")
        void rejectRequiresType() {
            assertThatThrownBy(() -> service.reject(2L, null, "사유만 있음"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("거절 유형");
        }

        @Test
        @DisplayName("거절 사례에는 유형을 앞에 붙이고, 글이 없어도 유형만으로 싣는다")
        void rejectionNotesCarryType() {
            when(draftRepository.findRecentRejectionNotes(any())).thenReturn(List.of(
                    new NoteRow("질문1", "정답만 길다", RejectType.ANSWER_LEAK),
                    new NoteRow("질문2", null, RejectType.FORMAT),
                    new NoteRow("질문3", "옛 거절", null)));

            assertThat(service.findRecentRejectionNotes()).extracting(RejectionNote::reason)
                    .containsExactly("[정답 단서 누설] 정답만 길다", "[형식 위반]", "옛 거절");
        }

        @Test
        @DisplayName("없는 초안이면 LLM_001")
        void draftNotFound() {
            when(draftRepository.findById(404L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.approve(404L))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.LLM_001);
        }

        /* ── 복구(실수 거절 취소) ─────────────────────────────── */

        @Test
        @DisplayName("거절한 초안을 되돌리면 검수 대기로 돌아간다")
        void restoreRejectedDraft() {
            GeneratedProblemDraft draft = mcDraft();
            draft.reject("실수로 거절");
            when(draftRepository.findById(3L)).thenReturn(Optional.of(draft));

            service.restore(3L);

            assertThat(draft.getStatus()).isEqualTo(DraftStatus.PENDING);
            assertThat(draft.getReviewedAt()).as("미처리 상태로 돌아간다").isNull();
        }

        /**
         * 거절 사유를 남기는 것이 <b>복구 여부를 구분하는 유일한 단서</b>다.
         * status=PENDING인데 rejectReason이 있으면 "한 번 거절됐다가 복구된 초안"이라는 뜻 —
         * 컬럼을 새로 만들지 않고 이 조합으로 표현하기로 했으므로 지우면 그 정보가 사라진다.
         */
        @Test
        @DisplayName("복구해도 거절 사유는 남는다 — 왜 거절했었는지가 다음 판단의 재료다")
        void restoreKeepsRejectReason() {
            GeneratedProblemDraft draft = mcDraft();
            draft.reject("보기 3번이 사실과 다름");
            when(draftRepository.findById(4L)).thenReturn(Optional.of(draft));

            service.restore(4L);

            assertThat(draft.getRejectReason()).isEqualTo("보기 3번이 사실과 다름");
        }

        /**
         * <b>이 테스트가 복구 기능의 안전선이다.</b> 승인된 초안을 되돌릴 수 있으면 승인 버튼을
         * 또 누를 수 있고, 그러면 똑같은 문제가 두 개 등록된다 — 문제에는 문서의 slug 같은
         * 중복 방지 장치가 없어서 아무도 막아 주지 않는다.
         */
        @Test
        @DisplayName("승인된 초안은 되돌릴 수 없다 — 되돌리면 같은 문제가 두 번 등록된다")
        void cannotRestoreApprovedDraft() {
            GeneratedProblemDraft draft = mcDraft();
            draft.approve(42L);
            when(draftRepository.findById(5L)).thenReturn(Optional.of(draft));

            assertThatThrownBy(() -> service.restore(5L))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.LLM_002);

            assertThat(draft.getStatus()).as("실패했으면 상태가 그대로여야 한다")
                    .isEqualTo(DraftStatus.APPROVED);
        }

        @Test
        @DisplayName("검수 대기 중인 초안에 복구를 걸어도 막힌다 — 되돌릴 것이 없다")
        void cannotRestorePendingDraft() {
            when(draftRepository.findById(6L)).thenReturn(Optional.of(mcDraft()));

            assertThatThrownBy(() -> service.restore(6L))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.LLM_002);
        }

        @Test
        @DisplayName("복구한 뒤에는 다시 승인할 수 있다 — 복구의 목적 그 자체")
        void canApproveAfterRestore() {
            GeneratedProblemDraft draft = mcDraft();
            draft.reject("실수로 거절");
            when(draftRepository.findById(7L)).thenReturn(Optional.of(draft));
            when(adminProblemService.create(any())).thenReturn(new AdminProblemDetail(
                    99L, TestDomains.BACKEND_FRAMEWORK, Difficulty.INTERMEDIATE, ProblemType.MULTIPLE_CHOICE,
                    "트랜잭션 전파의 기본값",
                    "@Transactional 전파 문제", null, "해설", LocalDateTime.now(), List.of(), false));

            service.restore(7L);
            service.approve(7L);

            assertThat(draft.getStatus()).isEqualTo(DraftStatus.APPROVED);
            assertThat(draft.getApprovedProblemId()).isEqualTo(99L);
        }
    }
}
