package project.study.study_project.llm.service;

import project.study.study_project.llm.support.JsonMappers;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import project.study.study_project.TestDomains;
import project.study.study_project.quiz.service.AdminProblemService;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.llm.client.GeneratedProblemItem;
import project.study.study_project.llm.client.ProblemGenerator;
import project.study.study_project.llm.client.ProblemReview;
import project.study.study_project.llm.domain.GeneratedProblemDraft;
import project.study.study_project.llm.domain.ImportedDraftFile;
import project.study.study_project.llm.dto.GeneratedBatchFile;
import project.study.study_project.llm.repository.GeneratedProblemDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.domainsetting.support.DefaultDomains;
import project.study.study_project.quiz.repository.ProblemRepository;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 생성 결과 파일 흡수 테스트 — docs/14.
 *
 * <p><b>가짜 LlmProblemService를 쓰지 않고 진짜를 넣은 이유</b>가 이 테스트의 핵심이다.
 * 이 설계의 가장 중요한 약속은 "GitHub Actions가 만든 문제도 관리자 버튼으로 만든 문제와
 * <b>완전히 같은 규약 검증</b>을 통과한다"인데, 검증을 담당하는 LlmProblemService를 가짜로
 * 바꿔 버리면 정작 그 약속을 검증하지 못한다. 저장소만 가짜로 두고 검증 로직은 실물을 태운다.
 *
 * <p>{@code @TempDir}로 임시 파일을 만드는 이유: 실제 JSON 직렬화·역직렬화까지 통과시켜야
 * "필드 이름이 어긋나 값이 조용히 null로 들어오는" 종류의 사고를 잡을 수 있다.
 * 객체를 직접 넘기는 테스트는 그 부분을 건너뛴다.
 */
@ExtendWith(MockitoExtension.class)
class DraftImportServiceTest {

    @Mock
    private GeneratedProblemDraftRepository draftRepository;
    @Mock
    private ImportedDraftFileRepository importedFileRepository;
    @Mock
    private ProblemGenerator problemGenerator;
    @Mock
    private ProblemRepository problemRepository;
    @Mock
    private AdminProblemService adminProblemService;
    /**
     * 2026-09-17에 <b>필요해졌다.</b> 그전에는 여기 null을 넘기며 "파일 흡수는 등록 문서를
     * 조회하지 않는다"고 적어 두었는데, 중급이 두 편에서 캐게 되면서 저장 경로가 근거 편을
     * 가린다({@code SourceEditionRule}) — 그러려면 두 편의 본문을 읽어야 한다.
     *
     * <p>가짜는 기본값(빈 Optional)을 돌려주므로 아래 테스트들은 예전 그대로 동작한다.
     * 판정 재료가 없으면 기준 slug를 그대로 쓰는 것이 규칙이기 때문이다.
     */
    @Mock
    private DocumentRepository documentRepository;

    @TempDir
    Path tempDir;

    private final ObjectMapper objectMapper = JsonMappers.STRICT;
    private DraftImportService service;

    @BeforeEach
    void setUp() {
        // documentRepository는 2026-09-17부터 진짜(가짜 객체)가 필요하다 — 저장 경로가 근거 편을
        // 가리려고 두 편의 본문을 읽는다(SourceEditionRule). 그전 주석은 "이 경로는 문서를
        // 조회하지 않는다"였는데, 그 전제가 그날 바뀌었다.
        // reportService는 여전히 null이다. 파일 흡수는 되먹임 목록을 읽지 않는다(그것을 읽는 것은
        // 생성 경로다). 서비스가 null을 견디게 만들어 둔 자리다.
        // 이 테스트는 도메인을 항상 파일에서 명시해 넣으므로(부족 칸 자동 선택을 타지 않는다)
        // DomainSettingService.batchDomains()가 실제로 불릴 일이 없다 — 스텁 없이 가짜만 넘긴다
        // (Task 7, 2026-09-21: 후보 목록이 생성자 인자에서 서비스 참조로 바뀌었다).
        LlmProblemService llmProblemService = new LlmProblemService(
                problemGenerator, draftRepository, problemRepository, adminProblemService,
                documentRepository, null, objectMapper, event -> { }, "claude-opus-5",
                org.mockito.Mockito.mock(DomainSettingService.class),
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class));
        // domainCatalog는 실물(DefaultDomains.catalog())을 쓴다 — 11개 기본 분야만 "등록됨"으로
        // 본다. 이 파일들이 쓰는 TestDomains.NETWORK는 그 안에 있으므로 기존 테스트는 그대로
        // 통과하고, 아래 rejectsUnregisteredDomain은 그 밖의 코드로 거부를 확인한다.
        service = new DraftImportService(llmProblemService, importedFileRepository, objectMapper,
                DefaultDomains.catalog(),
                org.mockito.Mockito.mock(project.study.study_project.llm.repository.TopicQueueItemRepository.class),
                problemRepository, draftRepository);

        // saveAll은 받은 목록을 그대로 돌려준다 — 실제 JPA의 동작과 같게 흉내
        lenient().when(draftRepository.saveAll(any()))
                .thenAnswer(inv -> new ArrayList<GeneratedProblemDraft>(inv.getArgument(0)));
    }

    @Test
    @DisplayName("정상 파일을 읽으면 문제 수만큼 초안이 저장되고 흡수 이력이 남는다")
    void importsValidFile() throws Exception {
        Path file = writeBatchFile("2026-08-12.json", "claude-opus-5",
                validItem("TCP 3-way handshake의 순서로 옳은 것은?"),
                validItem("TIME_WAIT 상태가 존재하는 이유로 옳은 것은?"));

        int saved = service.importFile(file);

        assertThat(saved).isEqualTo(2);

        ArgumentCaptor<ImportedDraftFile> captor = ArgumentCaptor.forClass(ImportedDraftFile.class);
        verify(importedFileRepository).save(captor.capture());
        assertThat(captor.getValue().getFilename()).isEqualTo("2026-08-12.json");
        assertThat(captor.getValue().getDraftCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("파일에 적힌 모델명이 초안에 그대로 기록된다 — 현재 설정값으로 덮어쓰면 승인율 비교가 오염된다")
    void recordsModelFromFileNotCurrentSetting() throws Exception {
        // 서비스의 현재 설정은 claude-opus-5지만, 파일은 옛 모델로 생성된 것
        Path file = writeBatchFile("2026-08-01.json", "claude-opus-4-8",
                validItem("가상 메모리의 페이지 폴트가 발생하는 시점은?"));

        service.importFile(file);

        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getModel)
                .isEqualTo("claude-opus-4-8");
    }

    @Test
    @DisplayName("모델명이 비어 있으면 현재 설정값을 갖다 쓰지 않고 unknown으로 남긴다")
    void recordsUnknownWhenModelMissing() throws Exception {
        Path file = writeBatchFile("2026-08-02.json", null,
                validItem("인덱스가 있는데도 풀 스캔이 도는 경우로 옳은 것은?"));

        service.importFile(file);

        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getModel)
                .isEqualTo("unknown");
    }

    @Test
    @DisplayName("규약을 어긴 문제(정답 2개)는 건너뛰고 나머지만 저장한다 — 파일도 관리자 버튼과 같은 검증을 탄다")
    void skipsItemsViolatingContract() throws Exception {
        GeneratedProblemItem twoCorrect = new GeneratedProblemItem(
                "정답이 두 개인 잘못된 문제", "", "해설",
                List.of(new GeneratedProblemItem.GeneratedChoice("보기1", true),
                        new GeneratedProblemItem.GeneratedChoice("보기2", true),
                        new GeneratedProblemItem.GeneratedChoice("보기3", false),
                        new GeneratedProblemItem.GeneratedChoice("보기4", false)));

        Path file = writeBatchFile("2026-08-13.json", "claude-opus-5",
                validItem("정상 문제 1"), twoCorrect, validItem("정상 문제 2"));

        int saved = service.importFile(file);

        assertThat(saved).as("3개 중 규약 위반 1개는 제외").isEqualTo(2);
        // 걸러진 파일도 "처리 완료"로 기록한다 — 매 부팅마다 다시 읽고 다시 버리지 않기 위해(V7 주석)
        verify(importedFileRepository).save(any());
    }

    /**
     * 2단계: 4일 주기의 문제일에는 파일에 근거 문서 slug가 실려 온다. 그 값이 초안까지 닿지 않으면
     * 검수 화면에 "근거 문서" 링크가 안 뜨고, 승인해도 문제에 연결이 남지 않는다 —
     * 값이 조용히 사라지는 종류라 파일→초안 구간을 테스트로 못 박는다.
     */
    @Test
    @DisplayName("파일의 근거 문서 slug가 초안까지 그대로 전달된다")
    void carriesDocumentSlugFromFileToDraft() throws Exception {
        Path file = writeBatchFile("2026-08-13.json", "claude-opus-5", "xss-and-csrf",
                validItem("CSRF 토큰을 넣었는데도 계정이 탈취된 원인으로 옳은 것은?"));

        service.importFile(file);

        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getDocumentSlug)
                .isEqualTo("xss-and-csrf");
    }

    @Test
    @DisplayName("근거 문서 없이 만든 파일은 slug가 비어 있다 — 옛 파일도 그대로 흡수돼야 한다")
    void allowsMissingDocumentSlug() throws Exception {
        Path file = writeBatchFile("2026-08-14.json", "claude-opus-5",
                validItem("가상 메모리의 페이지 폴트가 발생하는 시점은?"));

        service.importFile(file);

        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getDocumentSlug)
                .isNull();
    }

    @Test
    @DisplayName("이 앱보다 새 형식의 결과 파일은 들여오지 않고 이력도 남기지 않는다 — 앱을 최신으로 맞추면 다시 시도된다")
    void skipsNewerFormatWithoutHistory() throws Exception {
        Path file = tempDir.resolve("2026-11-03.json");
        Files.writeString(file, """
                {
                  "formatVersion": %d,
                  "date": "2026-11-03",
                  "domain": "NETWORK",
                  "difficulty": "BEGINNER",
                  "type": "MULTIPLE_CHOICE",
                  "problems": []
                }
                """.formatted(project.study.study_project.llm.support.FileFormats.Kind.BATCH_PROBLEMS.current() + 1));

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(project.study.study_project.llm.support.FileFormats.NewerFormatException.class);
        verify(importedFileRepository, never()).save(any());
    }

    @Test
    @DisplayName("분야가 빠진 파일은 예외를 던지고 이력을 남기지 않는다 — 파일을 고치면 다음 부팅에 다시 시도된다")
    void rejectsFileWithMissingDomain() throws Exception {
        Path file = tempDir.resolve("2026-08-14.json");
        Files.writeString(file, """
                {
                  "date": "2026-08-14",
                  "difficulty": "BEGINNER",
                  "type": "MULTIPLE_CHOICE",
                  "model": "claude-opus-5",
                  "problems": []
                }
                """);

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(IllegalArgumentException.class);

        // 이력이 남으면 파일을 고쳐도 영영 다시 읽지 않는다 — 남기지 않는 것이 핵심
        verify(importedFileRepository, never()).save(any());
    }

    /**
     * 5번 작업: 형식은 맞지만(DomainCode 값 타입) 지금은 등록되지 않은 분야 — 배치가 도는
     * 클라우드는 스냅샷 파일로 분야 목록을 보므로, 그 뒤 관리자가 화면에서 분야를 지우면
     * 이런 파일이 생길 수 있다(위 domain 필드 검사 주석 참고). 이력을 남기지 않아야
     * 분야를 다시 등록했을 때 다음 부팅에 자동으로 재시도된다.
     */
    @Test
    @DisplayName("등록되지 않은 분야의 파일은 흡수하지 않고 이력도 남기지 않는다 — 분야를 되살리면 다음 부팅에 재시도된다")
    void rejectsFileWithUnregisteredDomain() throws Exception {
        Path file = tempDir.resolve("2026-08-17.json");
        Files.writeString(file, """
                {
                  "date": "2026-08-17",
                  "domain": "NOPE_X",
                  "difficulty": "BEGINNER",
                  "type": "MULTIPLE_CHOICE",
                  "model": "claude-opus-5",
                  "problems": []
                }
                """);

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NOPE_X");

        verify(importedFileRepository, never()).save(any());
        verify(draftRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("문제 목록이 빈 파일은 예외로 막는다 — 조용히 0건 성공으로 넘기면 사고를 놓친다")
    void rejectsEmptyProblemList() throws Exception {
        Path file = writeBatchFile("2026-08-15.json", "claude-opus-5");

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(IllegalArgumentException.class);

        verify(importedFileRepository, never()).save(any());
    }

    /* ── AI 검수 지적 (docs/22 §6 2단계) ─────────────────────── */

    /**
     * 지적의 번호는 파일 안 위치다. 가운데 문제가 규약 위반으로 빠지면 초안 목록의 위치가 밀리므로,
     * 번호로 붙이면 3번의 지적이 엉뚱한 초안에 달린다.
     */
    @Test
    @DisplayName("규약 위반으로 문제가 빠져도 AI 검수 지적은 제 문제의 초안에 붙는다")
    void attachesAiFindingsToTheRightDraftWhenItemsAreSkipped() throws Exception {
        GeneratedProblemItem twoCorrect = new GeneratedProblemItem(
                "정답이 두 개인 잘못된 문제", "", "해설",
                List.of(new GeneratedProblemItem.GeneratedChoice("보기1", true),
                        new GeneratedProblemItem.GeneratedChoice("보기2", true),
                        new GeneratedProblemItem.GeneratedChoice("보기3", false),
                        new GeneratedProblemItem.GeneratedChoice("보기4", false)));
        Path file = writeBatchFileWithFindings("2026-10-08.json",
                List.of(new ProblemReview.Finding(1, ProblemReview.FindingType.ANSWER_MISMATCH, "빠질 문제의 지적"),
                        new ProblemReview.Finding(2, ProblemReview.FindingType.CHOICE_CUE_LEAK, "보기만 봐도 고른다",
                                "4번만 길다"),
                        new ProblemReview.Finding(2, ProblemReview.FindingType.DIFFICULTY_MISMATCH, "초급으로 보인다")),
                validItem("정상 문제 1"), twoCorrect, validItem("정상 문제 2"));

        service.importFile(file);

        List<GeneratedProblemDraft> drafts = capturedDrafts();
        assertThat(drafts).extracting(GeneratedProblemDraft::getQuestion)
                .containsExactly("정상 문제 1", "정상 문제 2");
        // 검수를 돌린 파일이면 지적 없는 초안도 빈 목록이다 — null(검수 안 함)과 다르다
        assertThat(drafts.get(0).getAiFindingsJson()).isEqualTo("[]");
        assertThat(objectMapper.readTree(drafts.get(1).getAiFindingsJson()))
                .isEqualTo(objectMapper.readTree("""
                        [{"type":"CHOICE_CUE_LEAK","message":"보기만 봐도 고른다","detail":"4번만 길다"},
                         {"type":"DIFFICULTY_MISMATCH","message":"초급으로 보인다","detail":null}]
                        """));
    }

    @Test
    @DisplayName("검수 지적 칸이 없는 파일의 초안은 지적이 null이다 — 옛 파일과 검수 실패가 여기 든다")
    void leavesAiFindingsNullWhenFileHasNone() throws Exception {
        Path file = writeBatchFile("2026-08-14.json", "claude-opus-5", validItem("지적 칸이 없는 문제"));

        service.importFile(file);

        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getAiFindingsJson)
                .isNull();
    }

    @Test
    @DisplayName("번호가 범위를 벗어난 지적은 그것만 버리고 문제는 들여온다")
    void dropsFindingWithOutOfRangeIndex() throws Exception {
        Path file = writeBatchFileWithFindings("2026-10-09.json",
                List.of(new ProblemReview.Finding(7, ProblemReview.FindingType.NO_SUPPORT, "없는 문제의 지적")),
                validItem("하나뿐인 문제"));

        int saved = service.importFile(file);

        assertThat(saved).isEqualTo(1);
        assertThat(capturedDrafts()).singleElement()
                .extracting(GeneratedProblemDraft::getAiFindingsJson)
                .isEqualTo("[]");
    }

    /* ── 도우미 ──────────────────────────────────────────────── */

    /* ── 초급 유형 섞기(2026-11-27) ── */

    private static GeneratedProblemItem.GeneratedChoice pair(String left, String right) {
        return new GeneratedProblemItem.GeneratedChoice(left, false, "", right);
    }

    private static GeneratedProblemItem.GeneratedChoice step(String text) {
        return new GeneratedProblemItem.GeneratedChoice(text, false, "", "");
    }

    @Test
    @DisplayName("문제마다 유형이 다른 파일은 문제에 적힌 유형으로 초안을 만든다")
    void importMixedFileStoresTypePerProblem() throws Exception {
        GeneratedProblemItem ox = new GeneratedProblemItem("중지하면 요금이 0원이 된다.", "", "X", "스토리지 요금은 남는다.",
                List.of(), "", "중지와 요금", null, "").withType(ProblemType.OX);
        GeneratedProblemItem matching = new GeneratedProblemItem("부품과 비유를 짝지어라.", "", "", "부품마다 하는 일을 맞춘다.",
                List.of(pair("CPU", "요리사"), pair("메모리", "조리대"), pair("디스크", "냉장고"), pair("네트워크 장치", "창구")),
                "", "부품과 비유", null, "").withType(ProblemType.MATCHING);
        GeneratedProblemItem ordering = new GeneratedProblemItem("인스턴스가 만들어지는 순서대로 놓아라.", "", "4|2|1|3",
                "요청 다음에 컴퓨터를 고르고 몫을 뗀 뒤 운영체제를 켠다.",
                List.of(step("몫을 떼어 배정한다"), step("컴퓨터를 고른다"), step("운영체제가 켜진다"), step("사양을 골라 요청한다")),
                "", "인스턴스 생성 순서", null, "").withType(ProblemType.ORDERING);
        Path file = writeBatchFile("2026-11-27.json", "claude-opus-5",
                validItem("하이퍼바이저가 하는 일로 옳은 것은?").withType(ProblemType.MULTIPLE_CHOICE), ox, matching, ordering);

        service.importFile(file);

        assertThat(capturedDrafts()).extracting(GeneratedProblemDraft::getType)
                .containsExactly(ProblemType.MULTIPLE_CHOICE, ProblemType.OX, ProblemType.MATCHING, ProblemType.ORDERING);
    }

    @Test
    @DisplayName("문제에 유형 칸이 없는 옛 파일은 파일의 유형으로 저장한다")
    void importOldFileUsesFileType() throws Exception {
        GeneratedProblemItem ox = new GeneratedProblemItem("UDP는 순서를 보장한다.", "", "X", "UDP는 순서를 보장하지 않는다.",
                List.of(), "", "UDP 순서", null, "");
        GeneratedBatchFile batch = new GeneratedBatchFile("테스트용", "2026-08-20", "2026-08-20T21:17:00Z",
                TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.OX, "claude-opus-5", null, List.of(ox));
        Path file = tempDir.resolve("2026-08-20.json");
        objectMapper.writeValue(file.toFile(), batch);

        service.importFile(file);

        assertThat(capturedDrafts()).extracting(GeneratedProblemDraft::getType).containsExactly(ProblemType.OX);
    }

    private Path writeBatchFileWithFindings(String filename, List<ProblemReview.Finding> findings,
                                            GeneratedProblemItem... items) throws Exception {
        Path file = writeBatchFile(filename, "claude-opus-5", items);
        GeneratedBatchFile batch = objectMapper.readValue(file.toFile(), GeneratedBatchFile.class);
        objectMapper.writeValue(file.toFile(), batch.withReviewFindings(findings));
        return file;
    }

    @Test
    @DisplayName("파일의 자료(exhibit)는 초안의 코드 칸에 text 언어로 들어간다 — java면 자바 코스에 섞인다")
    void carriesExhibitToDraftCodeAsText() throws Exception {
        GeneratedProblemItem base = validItem("아래 연결 상태 집계에서 먼저 의심할 것으로 적절한 것은?");
        GeneratedProblemItem withExhibit = new GeneratedProblemItem(base.question(),
                "\n  State       Count\n  TIME-WAIT   28211\n    (ss -tan 집계)\n", base.answer(), base.explanation(), base.choices(),
                "", "", null, "");
        Path file = writeBatchFile("2026-10-31.json", "claude-opus-5", withExhibit);

        service.importFile(file);

        GeneratedProblemDraft draft = capturedDrafts().get(0);
        // 앞뒤 빈 줄과 공통 들여쓰기(2칸)만 걷는다. 그보다 더 들인 줄은 그만큼 남는다
        assertThat(draft.getCode()).isEqualTo("State       Count\nTIME-WAIT   28211\n  (ss -tan 집계)");
        assertThat(draft.getCodeLanguage()).isEqualTo(GeneratedProblemItem.EXHIBIT_LANGUAGE);
        assertThat(draft.getCodeKind()).isNull();
        assertThat(draft.exhibitOrNull()).isEqualTo(draft.getCode());
    }

    @Test
    @DisplayName("그림 자료(sequenceDiagram)는 mermaid 언어로 저장한다 — 화면과 관리 화면이 이 값으로 그림을 안다")
    void storesDiagramExhibitAsMermaid() throws Exception {
        GeneratedProblemItem base = validItem("아래 흐름에서 중복 결제를 막는 조치는?");
        GeneratedProblemItem diagram = new GeneratedProblemItem(base.question(),
                "sequenceDiagram\n  A->>P: 결제 요청\n  P-->>A: 승인", base.answer(), base.explanation(),
                base.choices(), "", "", null, "");
        Path file = writeBatchFile("2026-11-01.json", "claude-opus-5", diagram);

        service.importFile(file);

        GeneratedProblemDraft draft = capturedDrafts().get(0);
        assertThat(draft.getCodeLanguage()).isEqualTo(GeneratedProblemItem.EXHIBIT_DIAGRAM_LANGUAGE);
        assertThat(draft.exhibitOrNull()).startsWith("sequenceDiagram");
    }

    @Test
    @DisplayName("exhibit 칸이 없는 옛 파일도 그대로 흡수되고 코드 칸은 비어 있다")
    void importsOldFileWithoutExhibitField() throws Exception {
        Path file = writeBatchFile("2026-10-30.json", "claude-opus-5", validItem("옛 파일의 문제"));
        String json = Files.readString(file).replace("\"exhibit\":\"\",", "");
        assertThat(json).doesNotContain("exhibit");
        Files.writeString(file, json);

        service.importFile(file);

        GeneratedProblemDraft draft = capturedDrafts().get(0);
        assertThat(draft.getCode()).isNull();
        assertThat(draft.getCodeLanguage()).isNull();
    }

    /** 저장된 초안 목록을 잡아낸다(saveAll 인자). */
    @SuppressWarnings("unchecked")
    private List<GeneratedProblemDraft> capturedDrafts() {
        ArgumentCaptor<List<GeneratedProblemDraft>> captor = ArgumentCaptor.forClass(List.class);
        verify(draftRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    /** 규약을 지키는 객관식 문제 하나(보기 4개, 정답 1개). */
    private GeneratedProblemItem validItem(String question) {
        return new GeneratedProblemItem(question, "", "해설: 왜 정답인지와 오답의 오해를 설명한다.",
                List.of(new GeneratedProblemItem.GeneratedChoice("정답 보기", true),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 1", false),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 2", false),
                        new GeneratedProblemItem.GeneratedChoice("오답 보기 3", false)));
    }

    /** 근거 문서 없이 만든 파일 — 지금까지의 대부분이 이 형태다. */
    private Path writeBatchFile(String filename, String model, GeneratedProblemItem... items) throws Exception {
        return writeBatchFile(filename, model, null, items);
    }

    /** 실제 워크플로가 쓰는 것과 같은 형식으로 파일을 만든다(직렬화 경로까지 테스트에 포함). */
    private Path writeBatchFile(String filename, String model, String documentSlug,
                                GeneratedProblemItem... items) throws Exception {
        GeneratedBatchFile batch = new GeneratedBatchFile(
                "테스트용", filename.replace(".json", ""), "2026-08-12T21:17:00Z",
                TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE, model,
                documentSlug, List.of(items));
        Path file = tempDir.resolve(filename);
        objectMapper.writeValue(file.toFile(), batch);
        return file;
    }
}
