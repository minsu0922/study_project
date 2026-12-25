package project.study.study_project.llm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import project.study.study_project.TestDomains;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.domainsetting.support.DefaultDomains;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.domain.GeneratedDocumentDraft;
import project.study.study_project.llm.domain.ImportedDraftFile;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.dto.PolishResults;
import project.study.study_project.llm.repository.GeneratedDocumentDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.support.FileFormats;
import project.study.study_project.llm.support.JsonMappers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/** 개념편 초안 흡수(설계 2026-12-03 6.1 11번). 저장소만 가짜, 서비스는 진짜다(DocumentImportServiceTest와 같은 방침) */
@ExtendWith(MockitoExtension.class)
class DocumentImportConceptTest {

    @Mock
    private GeneratedDocumentDraftRepository draftRepository;
    @Mock
    private ImportedDraftFileRepository importedFileRepository;
    @Mock
    private DocumentRepository documentRepository;
    @Mock
    private AdminDocumentService adminDocumentService;
    @Mock
    private TopicQueueItemRepository topicQueueItemRepository;

    @TempDir
    Path tempDir;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private DocumentImportService service;

    @BeforeEach
    void setUp() {
        LlmDocumentService llm = new LlmDocumentService(draftRepository, documentRepository, adminDocumentService,
                objectMapper, event -> { }, DefaultDomains.catalog(), new DocumentFileSync(tempDir.toString()),
                topicQueueItemRepository);
        service = new DocumentImportService(llm, importedFileRepository, draftRepository, objectMapper,
                DefaultDomains.catalog(), documentRepository);
        lenient().when(draftRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static GeneratedDocumentItem item(String title, String slug, String body) {
        return new GeneratedDocumentItem(title, slug, "# " + title + "\n\n" + body + "\n", List.of("os"));
    }

    private Path write(Path dir, String name, GeneratedDocumentFile file) throws Exception {
        Files.createDirectories(dir);
        Path path = dir.resolve(name);
        Files.writeString(path, FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, file));
        return path;
    }

    private List<GeneratedDocumentDraft> savedDrafts() {
        ArgumentCaptor<GeneratedDocumentDraft> captor = ArgumentCaptor.forClass(GeneratedDocumentDraft.class);
        verify(draftRepository, atLeastOnce()).save(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void 세_편이_든_파일은_개념편부터_세_초안이_된다() throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile("n", "2026-12-04", "t", TestDomains.OS, "claude-opus-5",
                item("데드락", "deadlock", "## 바탕이 되는 개념\n입문"),
                item("데드락", "deadlock-advanced", "## 어떤 때 통하지 않는가\n심화"),
                null, null, null, null,
                new PolishResults(null, null, new PolishResults.Edition(true, null, List.of())), 25L,
                item("데드락", "deadlock-concept", "## 개념 정의 — 금고실\n개념"));
        Path path = write(tempDir.resolve("documents"), "2026-12-04.json", file);

        assertThat(service.importFile(path)).isEqualTo(3);

        List<GeneratedDocumentDraft> drafts = savedDrafts();
        assertThat(drafts).extracting(GeneratedDocumentDraft::getSlug)
                .containsExactly("deadlock-concept", "deadlock", "deadlock-advanced");
        assertThat(drafts.get(0).getPolishResultJson()).as("개념편 교정 교열 결과는 개념편 칸에서").contains("\"applied\":true");
        assertThat(drafts.get(1).getPolishResultJson()).isNull();
    }

    @Test
    void 개념편만_만든_파일은_개념편_한_초안이고_열쇠에_폴더가_붙는다() throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile("n", "2026-12-04", "t", TestDomains.OS, "claude-opus-5",
                null, null, null, null, null, null, null, 25L,
                item("데드락이 생기는 네 가지 조건", "four-conditions-of-deadlock-concept", "## 개념 정의 — 금고실\n개념"));
        Path path = write(tempDir.resolve("documents").resolve("concept"), "2026-12-04-four-conditions-of-deadlock.json", file);

        assertThat(service.importFile(path)).isEqualTo(1);

        assertThat(savedDrafts()).singleElement().satisfies(d -> {
            assertThat(d.getSlug()).isEqualTo("four-conditions-of-deadlock-concept");
            assertThat(d.getTopicId()).isEqualTo(25L);
        });
        ArgumentCaptor<ImportedDraftFile> history = ArgumentCaptor.forClass(ImportedDraftFile.class);
        verify(importedFileRepository).save(history.capture());
        assertThat(history.getValue().getFilename())
                .isEqualTo("documents/concept/2026-12-04-four-conditions-of-deadlock.json");
    }
}
