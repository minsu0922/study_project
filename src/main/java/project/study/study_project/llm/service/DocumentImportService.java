package project.study.study_project.llm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.llm.support.FileFormats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.client.DocumentEdition;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.domain.GeneratedDocumentDraft;
import project.study.study_project.llm.domain.ImportedDraftFile;
import project.study.study_project.llm.client.ReaderFinding;
import project.study.study_project.llm.dto.DraftFactFinding;
import project.study.study_project.llm.dto.DraftReaderFinding;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.dto.PolishResults;
import project.study.study_project.llm.client.ClaudeDocumentFactChecker;
import project.study.study_project.llm.repository.GeneratedDocumentDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.domainsetting.support.DomainCatalog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * 문서 생성 결과 파일 한 개를 검수 대기 초안으로 흡수한다 — docs/15.
 *
 * <p>{@link DraftImportService}(문제)의 문서판이다. 구조와 판단이 같다: <b>파일 하나가 곧
 * 트랜잭션 하나</b>이고(초안 저장과 흡수 도장이 갈라지면 중복되거나 증발한다),
 * 커밋된 JSON은 사람이 손댈 수 있으므로 신뢰하지 않고 {@link LlmDocumentService#saveDraft}라는
 * 같은 입구를 통과시킨다.
 *
 * <p><b>2026-09-03부터 파일 하나에 문서가 둘</b>이다(입문편·심화편). 전에는 "문서는 나눌 대상이
 * 없다"는 이유로 부분 성공 개념을 두지 않았는데, 이제는 둘 중 하나만 있는 파일이 정상적으로
 * 존재한다 — 옛 파일 15개에는 심화편 칸이 없고, 심화편 생성만 실패한 날도 생길 수 있다.
 * 그래서 반환값이 "몇 편을 저장했는가"(1 또는 2)가 됐다.
 *
 * <p><b>두 편을 한 트랜잭션에서 저장한다.</b> 나누면 입문편만 들어오고 심화편은 없는 상태로
 * 흡수 도장이 찍히는 경로가 생기는데, 도장이 파일 단위라 <b>다시 시도할 방법이 없다</b>.
 * 파일 하나가 곧 트랜잭션 하나라는 이 클래스의 원칙이 여기서도 그대로 맞는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentImportService {

    /**
     * 문서 파일이 놓이는 하위 디렉터리 — {@code DraftGeneratorCli.DOCUMENT_SUBDIR}과 같아야 한다.
     * (CLI는 스프링 밖에서 도는 독립 실행 클래스라 상수를 공유할 수 없어 값이 두 곳에 있다.
     * 어긋나면 생성은 되는데 흡수가 안 되므로, 아래 흡수 테스트가 실제 경로로 이를 지킨다.)
     */
    static final String DOCUMENT_SUBDIR = "documents";

    private final LlmDocumentService llmDocumentService;
    private final ImportedDraftFileRepository importedFileRepository;
    private final GeneratedDocumentDraftRepository draftRepository;
    private final ObjectMapper objectMapper;
    /** 분야 존재 확인용(5번 작업) — 아래 {@link #importFile} 주석의 "등록되지 않은 분야" 문단 참고. */
    private final DomainCatalog domainCatalog;
    private final DocumentRepository documentRepository;

    /**
     * 흡수 이력의 열쇠 — <b>폴더 이름을 반드시 포함한다</b>.
     *
     * <p><b>이게 없으면 문서가 조용히 사라진다.</b> 문제 파일과 문서 파일은 이름이 똑같다:
     * <pre>
     *   generated/2026-08-12.json            ← 문제
     *   generated/documents/2026-08-12.json  ← 문서
     * </pre>
     * {@code imported_draft_file}의 PK는 파일명 하나뿐이라, 파일명만 열쇠로 쓰면 문제 파일을
     * 먼저 흡수한 순간 도장이 찍히고 <b>문서 파일은 "이미 처리함"으로 건너뛰어진다</b>.
     * 예외도 로그도 없이 그냥 안 들어온다 — 이 프로젝트가 경계하는 "조용한 실패"의 전형이다.
     *
     * <p>구분자를 {@code /}로 못 박은 이유: {@code Path}를 그대로 문자열로 만들면 윈도우에서는
     * {@code documents\2026-08-12.json}, 리눅스(CI)에서는 {@code documents/...}가 되어
     * <b>같은 파일이 OS마다 다른 열쇠</b>가 된다. 그러면 DB를 옮겼을 때 전부 다시 흡수된다.
     */
    public static String importKey(String filename) {
        return DOCUMENT_SUBDIR + "/" + filename;
    }

    /** 개념편만 만든 파일이 놓이는 하위 폴더 — {@code DocumentBatch.CONCEPT_SUBDIR}과 같아야 한다 */
    static final String CONCEPT_SUBDIR = "concept";

    /** 개념편만 만든 파일의 흡수 열쇠. 날짜 파일과 이름이 겹치지 않아도 폴더까지 적어 둔다 */
    public static String conceptImportKey(String filename) {
        return DOCUMENT_SUBDIR + "/" + CONCEPT_SUBDIR + "/" + filename;
    }

    private static String keyOf(Path file) {
        String name = file.getFileName().toString();
        Path parent = file.getParent();
        return parent != null && parent.getFileName() != null && CONCEPT_SUBDIR.equals(parent.getFileName().toString())
                ? conceptImportKey(name) : importKey(name);
    }

    /**
     * 파일 하나를 읽어 <b>그 안의 모든 편</b>을 초안으로 저장하고 흡수 이력을 남긴다.
     *
     * @return 저장된 초안 수 — 들어 있는 편 수(개념편·입문편·심화편, 1~3)
     * @throws IOException              파일이 깨졌거나 형식이 다를 때 — 호출자가 그 파일만 건너뛴다
     * @throws IllegalArgumentException 분야가 없거나, 입문편 본문도 개념편 본문도 비었을 때
     */
    // IOException은 검사 예외라 기본값으로는 롤백하지 않는다. 반쯤 저장하고 이력 없이 커밋하면
    // 다음 부팅에 같은 파일을 다시 들여와 초안이 겹친다
    @Transactional(rollbackFor = IOException.class)
    public int importFile(Path file) throws IOException {
        GeneratedDocumentFile parsed = FileFormats.read(objectMapper, file, FileFormats.Kind.DOCUMENTS, GeneratedDocumentFile.class);

        // 손으로 편집됐거나 형식이 바뀐 파일을 조용히 통과시키지 않는다.
        // 여기서 예외를 던지면 이력이 남지 않아, 파일을 고치면 다음 부팅에 다시 시도된다(의도된 동작).
        GeneratedDocumentItem document = parsed.document();
        if (parsed.domain() == null) {
            throw new IllegalArgumentException("domain이 없습니다: " + file.getFileName());
        }
        DraftFileChecks.requireRegisteredDomain(domainCatalog, parsed.domain(), file);
        // 개념편만 만든 파일(설계 2026-12-03 6.1 10번)은 입문편 칸이 비어 있는 게 정상이다
        GeneratedDocumentItem concept = parsed.conceptDocument();
        if (!hasBody(document) && !hasBody(concept)) {
            throw new IllegalArgumentException("문서 본문이 비어 있습니다: " + file.getFileName());
        }

        String model = DraftFileChecks.modelOf(parsed.model());

        String key = keyOf(file);
        int saved = 0;
        // 개념편을 먼저 둔다. 검수함이 오래된 순이라 독자가 읽는 순서대로 줄을 선다
        if (hasBody(concept)) {
            saved += saveOne(parsed, concept, DocumentEdition.CONCEPT, model, key);
        }
        if (hasBody(document)) {
            saved += saveOne(parsed, document, DocumentEdition.BEGINNER, model, key);
        }

        // 심화편은 없을 수 있다 — 옛 파일과 심화편 생성만 실패한 날. 그건 결함이 아니라
        // 정상 경로이므로 예외를 던지지 않는다(GeneratedDocumentFile.advancedDocument 주석).
        GeneratedDocumentItem advanced = parsed.advancedDocument();
        if (hasBody(advanced)) {
            saved += saveOne(parsed, advanced, DocumentEdition.ADVANCED, model, key);
        }

        importedFileRepository.save(ImportedDraftFile.of(key, saved));
        return saved;
    }

    /**
     * V45 전에 흡수한 파일의 사실 검수 지적을 그 초안에 채워 넣는다. 이미 채운 초안은 건드리지 않는다.
     *
     * <p>초안은 slug와 본문이 같은 것으로 찾는다. 같은 slug로 다시 뽑은 초안은 본문이 달라 섞이지 않는다.
     *
     * @return 채운 초안 수
     */
    @Transactional(rollbackFor = IOException.class)
    public int backfillFactFindings(Path file) throws IOException {
        GeneratedDocumentFile parsed = FileFormats.read(objectMapper, file, FileFormats.Kind.DOCUMENTS, GeneratedDocumentFile.class);
        if (parsed.factFindings() == null) {
            return 0;
        }
        int filled = 0;
        for (GeneratedDocumentItem item : java.util.Arrays.asList(parsed.conceptDocument(), parsed.document(), parsed.advancedDocument())) {
            if (item == null || item.contentMd() == null || item.slug() == null) {
                continue;
            }
            for (GeneratedDocumentDraft draft : draftRepository.findBySlugAndFactFindingsJsonIsNull(item.slug().strip())) {
                if (item.contentMd().equals(draft.getContentMd())) {
                    draft.recordFactFindings(factFindingsJsonOf(parsed, item));
                    filled++;
                }
            }
        }
        return filled;
    }

    /**
     * 두 편의 지적이 한 목록으로 오므로 인용이 이 편 본문에 있는 것만 담는다.
     * 파일에 검수 결과가 없으면 {@code null}(검수 안 돌림), 있는데 이 편 것이 없으면 빈 목록이다.
     */
    private String factFindingsJsonOf(GeneratedDocumentFile parsed, GeneratedDocumentItem item) throws IOException {
        if (parsed.factFindings() == null) {
            return null;
        }
        return objectMapper.writeValueAsString(
                ClaudeDocumentFactChecker.keepQuotedInDocument(parsed.factFindings(), item.contentMd()).stream()
                        .map(DraftFactFinding::of).toList());
    }

    private static boolean hasBody(GeneratedDocumentItem item) {
        return item != null && item.contentMd() != null && !item.contentMd().isBlank();
    }

    /** 독자 점검은 파일에 편별로 나뉘어 있다. 칸이 없거나 그 편을 못 돌렸으면 {@code null}(안 돌림) */
    private String readerFindingsJsonOf(GeneratedDocumentFile parsed, DocumentEdition edition) throws IOException {
        if (parsed.readerFindings() == null) {
            return null;
        }
        List<ReaderFinding> mine = parsed.readerFindings().of(edition);
        return mine == null ? null : objectMapper.writeValueAsString(mine.stream().map(DraftReaderFinding::of).toList());
    }

    /** 교정 교열 결과도 편별이다. 칸이 없거나 그 편 결과가 없으면 {@code null}(교정 교열 안 돌림) */
    private String polishResultJsonOf(GeneratedDocumentFile parsed, DocumentEdition edition) throws IOException {
        if (parsed.polishResults() == null) {
            return null;
        }
        PolishResults.Edition mine = parsed.polishResults().of(edition);
        return mine == null ? null : objectMapper.writeValueAsString(mine);
    }

    /** 한 편을 초안으로 저장하고 로그를 남긴다 — 두 편의 처리가 갈리지 않도록 한 곳에 둔다. */
    private int saveOne(GeneratedDocumentFile parsed, GeneratedDocumentItem item, DocumentEdition edition,
                        String model, String key) throws IOException {
        // 한 편만 다시 만든 파일(--edition, SR #204)은 그대로 둔 편도 싣는다. 나간 문서와 본문이 같으면 검수할 것이 없다
        if (item.slug() != null && documentRepository.findBySlug(item.slug().strip())
                .filter(doc -> item.contentMd().equals(doc.getContentMd())).isPresent()) {
            log.info("문서 초안 건너뜀: {} — \"{}\"는 나간 문서와 본문이 같습니다", key, item.slug());
            return 0;
        }
        GeneratedDocumentDraft draft = llmDocumentService.saveDraft(parsed.domain(), item, model);
        draft.recordFactFindings(factFindingsJsonOf(parsed, item));
        draft.recordReaderFindings(readerFindingsJsonOf(parsed, edition));
        draft.recordPolishResult(polishResultJsonOf(parsed, edition));
        draft.recordTopic(parsed.topicId());
        log.info("문서 초안 흡수: {} — \"{}\" ({}, {}, 본문 {}자)",
                key, draft.getTitle(), parsed.domain(),
                ClaudeDocumentGenerator.editionOf(draft.getContentMd()).getDisplayName(),
                draft.getContentMd().length());
        return 1;
    }
}
