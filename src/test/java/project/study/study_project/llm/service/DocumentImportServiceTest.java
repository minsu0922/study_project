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
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.domain.DraftStatus;
import project.study.study_project.llm.domain.GeneratedDocumentDraft;
import project.study.study_project.llm.domain.ImportedDraftFile;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.repository.GeneratedDocumentDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.domainsetting.support.DefaultDomains;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 문서 생성 결과 파일 흡수 테스트 — docs/15.
 *
 * <p>{@code DraftImportServiceTest}(문제)와 같은 방침이다: 저장소만 가짜로 두고
 * {@link LlmDocumentService}는 <b>진짜를 넣는다</b>. 파일로 들어온 문서가 어떤 처리를 받는지가
 * 이 테스트의 관심사인데, 그 처리를 담당하는 서비스를 가짜로 바꾸면 아무것도 검증하지 못한다.
 *
 * <p>{@code @TempDir}로 실제 JSON 파일을 만들어 읽는 이유도 같다 — 필드 이름이 어긋나
 * 값이 조용히 {@code null}로 들어오는 사고는 객체를 직접 넘기는 테스트로는 잡히지 않는다.
 */
@ExtendWith(MockitoExtension.class)
class DocumentImportServiceTest {

    @Mock
    private GeneratedDocumentDraftRepository draftRepository;
    @Mock
    private ImportedDraftFileRepository importedFileRepository;
    /** 흡수 경로는 짝 편 대조를 타지 않는다(그건 검수 화면의 몫) — 생성자를 채우려고만 둔다. */
    @Mock
    private DocumentRepository documentRepository;
    @Mock
    private AdminDocumentService adminDocumentService;
    @Mock
    private project.study.study_project.llm.repository.TopicQueueItemRepository topicQueueItemRepository;

    @TempDir
    Path tempDir;

    private final ObjectMapper objectMapper = JsonMappers.STRICT;
    private DocumentImportService service;

    @BeforeEach
    void setUp() {
        LlmDocumentService llmDocumentService =
                new LlmDocumentService(
                        draftRepository, documentRepository, adminDocumentService,
                        objectMapper, event -> { }, DefaultDomains.catalog(),
                        new DocumentFileSync(tempDir.toString()), topicQueueItemRepository);
        // domainCatalog는 실물(DefaultDomains.catalog())을 쓴다 — 11개 기본 분야만 "등록됨"으로
        // 본다. 이 파일들이 쓰는 TestDomains.SYSTEM_DESIGN은 그 안에 있으므로 기존 테스트는
        // 그대로 통과하고, 아래 rejectsUnregisteredDomain은 그 밖의 코드로 거부를 확인한다.
        service = new DocumentImportService(llmDocumentService, importedFileRepository, draftRepository,
                objectMapper, DefaultDomains.catalog(), documentRepository);

        // save는 받은 엔티티를 그대로 돌려준다 — 실제 JPA의 동작과 같게 흉내
        lenient().when(draftRepository.save(any()))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("정상 파일을 읽으면 PENDING 초안 1건이 저장된다")
    void importsValidFile() throws Exception {
        Path file = writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of("cache", "performance")));

        int saved = service.importFile(file);

        assertThat(saved).isEqualTo(1);
        GeneratedDocumentDraft draft = capturedDraft();
        assertThat(draft.getTitle()).isEqualTo("캐시 전략");
        assertThat(draft.getSlug()).isEqualTo("cache-strategy");
        assertThat(draft.getDomain()).isEqualTo(TestDomains.SYSTEM_DESIGN);
        assertThat(draft.getStatus()).as("흡수된 초안은 항상 검수 대기 상태로 태어난다")
                .isEqualTo(DraftStatus.PENDING);
        assertThat(draft.getTagsJson()).isEqualTo("[\"cache\",\"performance\"]");
    }

    /**
     * <b>이 프로젝트에서 가장 조용한 실패가 될 뻔한 지점.</b> 문제 파일과 문서 파일은
     * 이름이 완전히 같다({@code 2026-08-12.json}). 흡수 이력의 열쇠가 파일명뿐이라면
     * 문제를 먼저 흡수한 순간 도장이 찍혀 <b>문서는 예외도 로그도 없이 건너뛰어진다</b>.
     */
    @Test
    @DisplayName("흡수 이력의 열쇠에 폴더가 붙는다 — 문제 파일과 이름이 같아서 안 붙이면 문서가 통째로 사라진다")
    void recordsHistoryKeyWithFolderPrefix() throws Exception {
        Path file = writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of("cache")));

        service.importFile(file);

        ArgumentCaptor<ImportedDraftFile> captor = ArgumentCaptor.forClass(ImportedDraftFile.class);
        verify(importedFileRepository).save(captor.capture());
        assertThat(captor.getValue().getFilename())
                .as("문제 파일의 열쇠(2026-08-12.json)와 반드시 달라야 한다")
                .isEqualTo("documents/2026-08-12.json");
    }

    @Test
    @DisplayName("열쇠 구분자는 OS와 무관하게 '/' — 윈도우에서 만든 이력을 리눅스에서 다시 읽어야 한다")
    void usesForwardSlashRegardlessOfOs() {
        assertThat(DocumentImportService.importKey("2026-08-12.json"))
                .isEqualTo("documents/2026-08-12.json")
                .doesNotContain("\\");
    }

    @Test
    @DisplayName("파일에 적힌 모델명이 초안에 그대로 기록된다 — 현재 설정값으로 덮으면 승인율 비교가 오염된다")
    void recordsModelFromFile() throws Exception {
        Path file = writeDocumentFile("2026-08-01.json", "claude-opus-4-8",
                item("가상 메모리", "virtual-memory", List.of("os")));

        service.importFile(file);

        assertThat(capturedDraft().getModel()).isEqualTo("claude-opus-4-8");
    }

    @Test
    @DisplayName("모델명이 비어 있으면 현재 설정값을 갖다 쓰지 않고 unknown으로 남긴다")
    void recordsUnknownWhenModelMissing() throws Exception {
        Path file = writeDocumentFile("2026-08-02.json", null,
                item("가상 메모리", "virtual-memory", List.of("os")));

        service.importFile(file);

        assertThat(capturedDraft().getModel()).isEqualTo("unknown");
    }

    /**
     * 문제 흡수와 <b>일부러 다르게</b> 만든 지점이다. 문제는 규약을 어긴 항목을 저장 단계에서
     * 버리지만(5개 중 1개니까), 문서는 하루 한 편이라 버리면 그날 결과가 0건이 된다.
     * 게다가 걸린 실물을 봐야 프롬프트를 어떻게 고칠지 알 수 있다.
     */
    @Test
    @DisplayName("검증에 걸리는 문서도 일단 흡수한다 — 버리면 그날 결과가 0건이고 고칠 단서도 사라진다")
    void importsEvenWhenValidationFails() throws Exception {
        // 필수 절이 하나도 없고 slug 형식도 틀린, 명백히 문제 있는 문서
        GeneratedDocumentItem broken = new GeneratedDocumentItem(
                "엉망 문서", "Bad_Slug", "# 엉망 문서\n\n아무 절도 없다.", List.of("x"));
        Path file = writeDocumentFile("2026-08-03.json", "claude-opus-5", broken);

        assertThat(service.importFile(file)).isEqualTo(1);
        verify(draftRepository).save(any());
        verify(importedFileRepository).save(any());
    }

    @Test
    @DisplayName("분야가 빠진 파일은 예외를 던지고 이력을 남기지 않는다 — 파일을 고치면 다음 부팅에 다시 시도된다")
    void rejectsFileWithMissingDomain() throws Exception {
        Path file = tempDir.resolve("2026-08-14.json");
        Files.writeString(file, """
                {
                  "date": "2026-08-14",
                  "model": "claude-opus-5",
                  "document": { "title": "제목", "slug": "slug", "contentMd": "본문", "tags": [] }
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
     * 이런 파일이 생길 수 있다(DocumentImportService.importFile의 domain 검사 주석 참고).
     * 이력을 남기지 않아야 분야를 다시 등록했을 때 다음 부팅에 자동으로 재시도된다.
     */
    @Test
    @DisplayName("등록되지 않은 분야의 파일은 흡수하지 않고 이력도 남기지 않는다 — 분야를 되살리면 다음 부팅에 재시도된다")
    void rejectsFileWithUnregisteredDomain() throws Exception {
        Path file = tempDir.resolve("2026-08-17.json");
        Files.writeString(file, """
                {
                  "date": "2026-08-17",
                  "domain": "NOPE_X",
                  "model": "claude-opus-5",
                  "document": { "title": "제목", "slug": "slug", "contentMd": "본문", "tags": [] }
                }
                """);

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NOPE_X");

        verify(importedFileRepository, never()).save(any());
        verify(draftRepository, never()).save(any());
    }

    @Test
    @DisplayName("본문이 빈 파일은 예외로 막는다 — 조용히 빈 초안을 만들면 검수함만 지저분해진다")
    void rejectsEmptyContent() throws Exception {
        Path file = writeDocumentFile("2026-08-15.json", "claude-opus-5",
                new GeneratedDocumentItem("제목", "slug", "   ", List.of()));

        assertThatThrownBy(() -> service.importFile(file))
                .isInstanceOf(IllegalArgumentException.class);

        verify(importedFileRepository, never()).save(any());
    }

    /**
     * 컬럼 길이(200자)를 넘는 제목은 DB가 예외를 던지고, 그러면 그날 문서가 통째로 날아간다.
     * 잘라서라도 대기함에 올리는 편이 낫다는 판단({@code LlmDocumentService.truncate} 주석).
     */
    @Test
    @DisplayName("제목이 컬럼 길이를 넘으면 잘라서 저장한다 — 통째로 버리는 것보다 낫다")
    void truncatesOverlongTitle() throws Exception {
        String longTitle = "가".repeat(250);
        Path file = writeDocumentFile("2026-08-16.json", "claude-opus-5",
                new GeneratedDocumentItem(longTitle, "long-title", "# 제목\n\n본문", List.of()));

        service.importFile(file);

        assertThat(capturedDraft().getTitle()).hasSize(200);
    }

    /* ── 도우미 ──────────────────────────────────────────────── */

    private GeneratedDocumentDraft capturedDraft() {
        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository).save(captor.capture());
        return captor.getValue();
    }

    private GeneratedDocumentItem item(String title, String slug, List<String> tags) {
        String content = """
                # %s

                ## 왜 필요한가
                내용.

                ## 면접에서 이렇게 물어본다
                **Q. 무엇인가?**
                답변 요점.

                ## 면접 한 줄 요약
                한 줄.
                """.formatted(title);
        return new GeneratedDocumentItem(title, slug, content, tags);
    }

    /** 실제 배치가 쓰는 것과 같은 형식으로 파일을 만든다(직렬화 경로까지 테스트에 포함). */
    private Path writeDocumentFile(String filename, String model, GeneratedDocumentItem document)
            throws Exception {
        return writeDocumentFile(filename, model, document, null);
    }

    private Path writeDocumentFile(String filename, String model, GeneratedDocumentItem document,
                                   GeneratedDocumentItem advanced) throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile(
                "테스트용", filename.replace(".json", ""), "2026-08-12T21:17:00Z",
                TestDomains.SYSTEM_DESIGN, model, document, advanced);
        Path path = tempDir.resolve(filename);
        objectMapper.writeValue(path.toFile(), file);
        return path;
    }

    @Test
    @DisplayName("문서 파일의 topicId가 입문편·심화편 초안 둘 다에 실린다")
    void importCarriesTopicIdToBothEditions() throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트용", "2026-11-28", "2026-11-28T00:00:00Z",
                TestDomains.SYSTEM_DESIGN, "claude-opus-5",
                itemWith("캐시 전략", "cache-strategy", "입문 문장이다."),
                itemWith("캐시 심화", "cache-strategy-advanced", "심화 문장이다."))
                .withTopicId(77L);
        Path path = tempDir.resolve("2026-11-28.json");
        objectMapper.writeValue(path.toFile(), file);

        service.importFile(path);

        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(GeneratedDocumentDraft::getTopicId)
                .containsExactly(77L, 77L);
    }

    @Test
    @DisplayName("topicId 칸이 없는 옛 파일은 null로 들어온다")
    void oldFileWithoutTopicIdImportsAsNull() throws Exception {
        service.importFile(writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of())));
        assertThat(capturedDraft().getTopicId()).isNull();
    }

    /* ── 2026-09-03: 파일 하나에 두 편 ───────────────────────────── */

    /**
     * 심화편까지 <b>같은 트랜잭션에서</b> 초안이 되는지.
     *
     * <p>흡수 도장({@code imported_draft_file})은 파일 단위다. 입문편만 넣고 도장을 찍으면
     * 심화편은 <b>다시 시도할 방법이 없다</b> — 다음 부팅에 그 파일은 "이미 처리함"으로
     * 건너뛰어지고, 나흘 뒤 고급 날에 근거가 없다는 사실만 로그에 남는다.
     */
    @Test
    @DisplayName("입문편과 심화편이 함께 초안이 된다 — 도장이 파일 단위라 한쪽만 넣으면 되돌릴 수 없다")
    void importsBothEditions() throws Exception {
        Path file = writeDocumentFile("2026-09-07.json", "claude-opus-5",
                item("스레드는 무엇을 따로 갖는가", "thread-memory", List.of("os")),
                item("스레드 공유가 사고가 되는 순간", "thread-memory-advanced", List.of("os")));

        assertThat(service.importFile(file)).isEqualTo(2);

        ArgumentCaptor<ImportedDraftFile> stamp = ArgumentCaptor.forClass(ImportedDraftFile.class);
        verify(importedFileRepository).save(stamp.capture());
        assertThat(stamp.getValue().getDraftCount())
                .as("도장에 적히는 건수도 실제 저장 수를 따라가야 한다")
                .isEqualTo(2);
    }

    /** SR #204: 한 편만 다시 만든 파일은 그대로 둔 편도 싣는다. 나간 문서와 본문이 같은 편은 초안으로 넣지 않는다 */
    @Test
    @DisplayName("나간 문서와 본문이 같은 편은 건너뛰고 새로 만든 편만 초안이 된다")
    void skipsEditionIdenticalToPublishedDocument() throws Exception {
        GeneratedDocumentItem beginner = item("스레드는 무엇을 따로 갖는가", "thread-memory", List.of("os"));
        project.study.study_project.document.domain.Document published =
                org.mockito.Mockito.mock(project.study.study_project.document.domain.Document.class);
        org.mockito.Mockito.when(published.getContentMd()).thenReturn(beginner.contentMd());
        org.mockito.Mockito.when(documentRepository.findBySlug("thread-memory"))
                .thenReturn(java.util.Optional.of(published));
        Path file = writeDocumentFile("2026-12-18-thread-memory-advanced.json", "claude-opus-5",
                beginner, item("스레드 공유가 사고가 되는 순간", "thread-memory-advanced", List.of("os")));

        assertThat(service.importFile(file)).isEqualTo(1);
        assertThat(capturedDraft().getSlug()).isEqualTo("thread-memory-advanced");
    }

    /**
     * 심화편이 <b>없어도 정상</b>이다 — 2026-09-03 이전 파일 15개에는 그 칸이 아예 없고,
     * 심화편 생성만 실패한 날도 있을 수 있다. 여기서 예외를 던지면 옛 파일이 통째로 막히고,
     * 그 날짜들의 문제 생성이 조용히 폴백으로 떨어진다.
     */
    @Test
    @DisplayName("심화편이 없는 파일도 그대로 흡수한다 — 옛 파일 15개에는 그 칸이 없다")
    void importsBeginnerOnlyFile() throws Exception {
        Path file = writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of("cache")), null);

        assertThat(service.importFile(file)).isEqualTo(1);
    }

    /* ── 2026-11-01: 사실 검수 지적을 편마다 담는다(V45) ─────────────── */

    @Test
    @DisplayName("사실 검수 지적은 인용이 그 편 본문에 있는 것만 그 초안에 담긴다")
    void splitsFactFindingsByEdition() throws Exception {
        GeneratedDocumentItem beginner = itemWith("캐시 전략", "cache-strategy", "입문편에만 있는 문장이다.");
        GeneratedDocumentItem advanced = itemWith("캐시 심화", "cache-strategy-advanced", "심화편에만 있는 문장이다.");
        Path file = writeFileWithFacts("2026-11-01.json", beginner, advanced, List.of(
                fact("입문편에만 있는 문장이다."), fact("심화편에만 있는 문장이다."), fact("어디에도 없는 문장")));

        service.importFile(file);

        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().get(0).getFactFindingsJson())
                .contains("입문편에만").doesNotContain("심화편에만").doesNotContain("어디에도");
        assertThat(captor.getAllValues().get(1).getFactFindingsJson())
                .contains("심화편에만").doesNotContain("입문편에만");
    }

    @Test
    @DisplayName("파일에 사실 검수 결과가 없으면 지적은 null, 있는데 그 편 것이 없으면 빈 목록이다")
    void distinguishesUncheckedFromNoFindings() throws Exception {
        service.importFile(writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of())));
        assertThat(capturedDraft().getFactFindingsJson()).isNull();

        org.mockito.Mockito.clearInvocations(draftRepository);
        service.importFile(writeFileWithFacts("2026-11-02.json",
                itemWith("캐시 전략", "cache-strategy", "본문."), null, List.of(fact("다른 문장"))));
        assertThat(capturedDraft().getFactFindingsJson()).isEqualTo("[]");
    }

    @Test
    @DisplayName("이미 흡수한 파일은 slug와 본문이 같은 빈 초안에만 지적을 채운다")
    void backfillsOnlyMatchingDraft() throws Exception {
        GeneratedDocumentItem beginner = itemWith("캐시 전략", "cache-strategy", "틀린 문장이다.");
        GeneratedDocumentDraft same = GeneratedDocumentDraft.pending(TestDomains.SYSTEM_DESIGN, "캐시 전략",
                "cache-strategy", beginner.contentMd(), null, "m");
        GeneratedDocumentDraft retried = GeneratedDocumentDraft.pending(TestDomains.SYSTEM_DESIGN, "캐시 전략",
                "cache-strategy", "다시 뽑은 다른 본문", null, "m");
        lenient().when(draftRepository.findBySlugAndFactFindingsJsonIsNull("cache-strategy"))
                .thenReturn(List.of(same, retried));

        int filled = service.backfillFactFindings(
                writeFileWithFacts("2026-10-30.json", beginner, null, List.of(fact("틀린 문장이다."))));

        assertThat(filled).isEqualTo(1);
        assertThat(same.getFactFindingsJson()).contains("틀린 문장이다.");
        assertThat(retried.getFactFindingsJson()).isNull();
    }

    private GeneratedDocumentItem itemWith(String title, String slug, String sentence) {
        return new GeneratedDocumentItem(title, slug, "# %s\n\n## 왜 필요한가\n%s\n".formatted(title, sentence), List.of());
    }

    private project.study.study_project.llm.client.FactCheckFinding fact(String quote) {
        return new project.study.study_project.llm.client.FactCheckFinding(quote,
                project.study.study_project.llm.client.FactCheckFinding.Kind.FACT_ERROR, "이유", "바로잡은 문장",
                project.study.study_project.llm.client.FactCheckFinding.Confidence.HIGH);
    }

    /* ── 2026-11-20: 독자 점검 지적을 편마다 담는다(V49) ─────────────── */

    private static project.study.study_project.llm.client.ReaderFinding reader(String quote) {
        return new project.study.study_project.llm.client.ReaderFinding(
                project.study.study_project.llm.client.ReaderFinding.Kind.BLOCK,
                project.study.study_project.llm.client.ReaderFinding.Type.UNDEFINED_TERM,
                project.study.study_project.llm.client.ReaderFinding.Weight.PAUSE, "왜 필요한가", quote, "", "모른다",
                new project.study.study_project.llm.client.ReaderFinding.Suggestion(
                        project.study.study_project.llm.client.ReaderFinding.Op.NEED_HUMAN, "", "", "물음"));
    }

    @Test
    @DisplayName("독자 점검 지적은 편별 목록이 그 편 초안에 담긴다")
    void importStoresReaderFindingsPerEdition() throws Exception {
        GeneratedDocumentItem beginner = itemWith("캐시 전략", "cache-strategy", "입문 문장이다.");
        GeneratedDocumentItem advanced = itemWith("캐시 심화", "cache-strategy-advanced", "심화 문장이다.");
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트용", "2026-11-20", "2026-11-20T00:00:00Z",
                TestDomains.SYSTEM_DESIGN, "claude-opus-5", beginner, advanced)
                .withReaderFindings(new project.study.study_project.llm.dto.ReaderFindings(
                        List.of(reader("입문 문장이다."), reader("입문 문장이다.")), List.of(reader("심화 문장이다."))));
        Path path = tempDir.resolve("2026-11-20.json");
        objectMapper.writeValue(path.toFile(), file);

        service.importFile(path);

        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        List<?> beg = objectMapper.readValue(captor.getAllValues().get(0).getReaderFindingsJson(), List.class);
        List<?> adv = objectMapper.readValue(captor.getAllValues().get(1).getReaderFindingsJson(), List.class);
        assertThat(beg).hasSize(2);
        assertThat(adv).hasSize(1);
        assertThat(captor.getAllValues().get(1).getReaderFindingsJson()).contains("심화 문장이다.");
    }

    @Test
    @DisplayName("파일에 독자 점검 칸이 없으면 초안의 독자 점검은 null이다")
    void importWithoutReaderFindingsLeavesNull() throws Exception {
        service.importFile(writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of())));
        assertThat(capturedDraft().getReaderFindingsJson()).isNull();
    }

    @Test
    @DisplayName("교정 교열 결과는 그 편 초안에 담기고, 칸이 없는 옛 파일은 null이다")
    void importStoresPolishResultPerEdition() throws Exception {
        GeneratedDocumentItem beginner = itemWith("캐시 전략", "cache-strategy", "입문 문장이다.");
        GeneratedDocumentItem advanced = itemWith("캐시 심화", "cache-strategy-advanced", "심화 문장이다.");
        var results = new project.study.study_project.llm.dto.PolishResults(
                new project.study.study_project.llm.dto.PolishResults.Edition(true, null,
                        List.of("보존 대조 실패: 수치가 다릅니다 (「## 무엇인가」 아래)")),
                new project.study.study_project.llm.dto.PolishResults.Edition(false, "교정 교열 호출 실패: 시간 초과", List.of()));
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트용", "2026-11-26", "2026-11-26T00:00:00Z",
                TestDomains.SYSTEM_DESIGN, "claude-opus-5", beginner, advanced)
                .withPolished(beginner, advanced, null, null, results);
        Path path = tempDir.resolve("2026-11-26.json");
        objectMapper.writeValue(path.toFile(), file);

        service.importFile(path);

        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(objectMapper.readValue(captor.getAllValues().get(0).getPolishResultJson(),
                project.study.study_project.llm.dto.PolishResults.Edition.class)).isEqualTo(results.beginner());
        assertThat(captor.getAllValues().get(1).getPolishResultJson()).contains("교정 교열 호출 실패");
    }

    @Test
    @DisplayName("파일에 교정 교열 결과 칸이 없으면 초안의 교정 교열 결과는 null이다")
    void importWithoutPolishResultLeavesNull() throws Exception {
        service.importFile(writeDocumentFile("2026-08-12.json", "claude-opus-5",
                item("캐시 전략", "cache-strategy", List.of())));
        assertThat(capturedDraft().getPolishResultJson()).isNull();
    }

    private Path writeFileWithFacts(String filename, GeneratedDocumentItem document, GeneratedDocumentItem advanced,
                                    List<project.study.study_project.llm.client.FactCheckFinding> facts) throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile(
                "테스트용", filename.replace(".json", ""), "2026-11-01T00:00:00Z",
                TestDomains.SYSTEM_DESIGN, "claude-opus-5", document, advanced).withFactFindings(facts);
        Path path = tempDir.resolve(filename);
        objectMapper.writeValue(path.toFile(), file);
        return path;
    }
}
