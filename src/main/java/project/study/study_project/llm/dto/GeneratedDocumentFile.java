package project.study.study_project.llm.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import project.study.study_project.llm.support.FileFormats;

import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.client.FactCheckFinding;
import project.study.study_project.llm.client.GeneratedDocumentItem;

import java.util.List;

/**
 * 생성된 개념 문서 파일({@code generated/documents/YYYY-MM-DD.json})의 형태 — docs/15.
 *
 * <p>{@link GeneratedBatchFile}(문제)과 같은 역할이다. 클라우드에서 만들어 저장소에 커밋하고
 * 로컬 앱이 기동할 때 검수 대기 초안으로 흡수한다.
 *
 * <p><b>왜 하위 디렉터리에 두는가</b>: 문제 파일({@code generated/YYYY-MM-DD.json})과 이름이
 * 겹치지 않아야 하는데, 접두사로 구분하면({@code doc-2026-08-12.json}) 기존 문제 흡수 코드가
 * 그 파일까지 읽으려다 파싱에 실패한다 — 형식이 다르기 때문. 디렉터리를 나누면
 * {@code Files.list()}가 하위 디렉터리를 {@code .json} 필터에서 자연스럽게 걸러 주므로
 * <b>기존 코드를 한 줄도 안 고치고</b> 분리된다. 이름 규칙보다 구조로 나누는 쪽이 안전하다.
 *
 * <h2>2026-09-03 — 한 파일에 두 편</h2>
 *
 * <p>주제 한 편을 입문편·심화편으로 가르면서 칸이 하나 늘었다. <b>파일을 둘로 나누지 않은
 * 이유</b>는 근거 문서를 가리키는 유일한 통로가 <b>날짜</b>이기 때문이다
 * ({@code --document-date}). 파일을 나누면 이름 규칙이 하나 더 생기고, 그 규칙을 아는 곳과
 * 모르는 곳이 갈린다 — {@code --suffix}를 문서에 적용하지 않기로 한 것과 같은 판단이다.
 * 두 편은 같은 주기에 함께 태어나 함께 쓰이므로 한 봉투에 담는 편이 맞다.
 *
 * <p><b>{@code advancedDocument}는 없을 수 있다.</b> 2026-09-03 이전에 만든 파일 15개에는
 * 이 칸이 없고, 앞으로도 심화편 생성만 실패하는 날이 있을 수 있다. 읽는 쪽은 언제나
 * {@code null}을 각오해야 한다 — 없으면 고급 날에 입문편으로 폴백한다
 * ({@code DraftGeneratorCli.findSourceDocument}). 새 칸을 필수로 만들면 옛 파일 15개가
 * 통째로 파싱 실패하고, 그 순간 그 날짜들의 문제 생성이 조용히 폴백으로 떨어진다.
 *
 * @param note             파일을 직접 열어 본 사람을 위한 안내(기계는 읽지 않음)
 * @param date             생성 기준 날짜(한국 날짜) — 파일명과 같다
 * @param generatedAt      실제 생성 시각(ISO-8601, UTC)
 * @param domain           문서의 분야 — 두 편이 공유한다
 * @param model            실제 호출에 쓴 모델 ID — 초안에 기록해 품질 비교에 쓴다
 * @param document         입문편(검증 전 원본). 초급·중급 문제의 근거
 * @param advancedDocument 심화편(검증 전 원본). 고급 문제의 근거.
 *                         2026-09-03 이전 파일과 심화편 생성이 실패한 날에는 {@code null}
 * @param factFindings     두 편의 사실 검수 지적(docs/22 §6). 문제를 만드는 날 근거 문장과 대조한다.
 *                         2026-10-13 이전 파일과 검수가 두 편 다 실패한 날에는 {@code null}
 * @param originalDocument         교정 교열을 채택했을 때 교정 교열 전 입문편(2026-11-18). 교정 교열하지 않았거나 원본을 쓴 편은 {@code null}
 * @param originalAdvancedDocument 같은 뜻의 심화편 칸. 교정 교열 전후를 되짚을 기록은 이 두 칸뿐이다(한 커밋에 들어가 git에 안 남는다)
 * @param readerFindings   편별 독자 점검 지적(2026-11-20). 독자 점검을 안 돌린 파일은 {@code null}
 * @param polishResults    편별 교정 교열 결과(2026-11-26). 교정 교열을 안 돌린 파일은 {@code null}
 * @param topicId          이 글의 주제 id(topic_queue). 주제 없이 만든 파일은 {@code null}
 * @param conceptDocument  개념편(2026-12-03). 개념편 「글의 주제」가 없는 주제는 {@code null}
 */
@JsonIgnoreProperties({FileFormats.FIELD}) // 형식 버전은 FileFormats가 확인한다. 직접 읽는 곳이 이 칸 때문에 실패하지 않게 한다
public record GeneratedDocumentFile(
        String note,
        String date,
        String generatedAt,
        DomainCode domain,
        String model,
        GeneratedDocumentItem document,
        GeneratedDocumentItem advancedDocument,
        List<FactCheckFinding> factFindings,
        GeneratedDocumentItem originalDocument,
        GeneratedDocumentItem originalAdvancedDocument,
        // 안 돌린 날은 칸을 쓰지 않는다. null로라도 쓰면 이 칸을 모르는 옛 앱이 엄격한 읽기로 파일 흡수에 실패한다
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        ReaderFindings readerFindings,
        // 교정 교열을 안 돌린 날은 쓰지 않는다. 이유는 바로 위 칸과 같다
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        PolishResults polishResults,
        // 없으면 쓰지 않는다. 이유는 위 두 칸과 같다
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Long topicId,
        // 개념편(2026-12-03). 개념편은 선택이라 없는 날이 대부분이다 — 없으면 쓰지 않는다. 이유는 위 칸들과 같다
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        GeneratedDocumentItem conceptDocument,
        // 교정 교열을 채택한 날의 개념편 원고. 없으면 쓰지 않는다. 이유는 위 칸들과 같다
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        GeneratedDocumentItem originalConceptDocument
) {

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings, GeneratedDocumentItem originalDocument,
                                 GeneratedDocumentItem originalAdvancedDocument, ReaderFindings readerFindings,
                                 PolishResults polishResults, Long topicId, GeneratedDocumentItem conceptDocument) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, readerFindings, polishResults, topicId, conceptDocument, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings, GeneratedDocumentItem originalDocument,
                                 GeneratedDocumentItem originalAdvancedDocument, ReaderFindings readerFindings,
                                 PolishResults polishResults, Long topicId) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, readerFindings, polishResults, topicId, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings, GeneratedDocumentItem originalDocument,
                                 GeneratedDocumentItem originalAdvancedDocument, ReaderFindings readerFindings,
                                 PolishResults polishResults) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, readerFindings, polishResults, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings, GeneratedDocumentItem originalDocument,
                                 GeneratedDocumentItem originalAdvancedDocument, ReaderFindings readerFindings) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, readerFindings, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings, null, null);
    }

    public GeneratedDocumentFile(String note, String date, String generatedAt, DomainCode domain, String model,
                                 GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                 List<FactCheckFinding> factFindings, GeneratedDocumentItem originalDocument,
                                 GeneratedDocumentItem originalAdvancedDocument) {
        this(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, null);
    }

    public GeneratedDocumentFile withFactFindings(List<FactCheckFinding> findings) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument, findings,
                originalDocument, originalAdvancedDocument, readerFindings, polishResults, topicId, conceptDocument, originalConceptDocument);
    }

    public GeneratedDocumentFile withReaderFindings(ReaderFindings findings) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument, factFindings,
                originalDocument, originalAdvancedDocument, findings, polishResults, topicId, conceptDocument, originalConceptDocument);
    }

    /** 교정본을 본문 칸에, 교정 교열 전 원고를 원본 칸에 둔다. 채택하지 않은 편은 원본 칸에 {@code null}을 넘긴다. */
    public GeneratedDocumentFile withPolished(GeneratedDocumentItem document, GeneratedDocumentItem advancedDocument,
                                              GeneratedDocumentItem originalDocument,
                                              GeneratedDocumentItem originalAdvancedDocument,
                                              PolishResults results) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument,
                factFindings, originalDocument, originalAdvancedDocument, readerFindings, results, topicId,
                conceptDocument, originalConceptDocument);
    }

    /** 세 편 판. 개념편을 교정 교열하지 않은 날은 개념편 원고 칸에 {@code null}을 넘긴다 */
    public GeneratedDocumentFile withPolished(GeneratedDocumentItem concept, GeneratedDocumentItem document,
                                              GeneratedDocumentItem advancedDocument,
                                              GeneratedDocumentItem originalConcept,
                                              GeneratedDocumentItem originalDocument,
                                              GeneratedDocumentItem originalAdvancedDocument,
                                              PolishResults results) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument,
                factFindings, originalDocument, originalAdvancedDocument, readerFindings, results, topicId,
                concept, originalConcept);
    }

    public GeneratedDocumentFile withTopicId(Long topicId) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument,
                factFindings, originalDocument, originalAdvancedDocument, readerFindings, polishResults, topicId, conceptDocument, originalConceptDocument);
    }

    public GeneratedDocumentFile withConceptDocument(GeneratedDocumentItem concept) {
        return new GeneratedDocumentFile(note, date, generatedAt, domain, model, document, advancedDocument,
                factFindings, originalDocument, originalAdvancedDocument, readerFindings, polishResults, topicId, concept, originalConceptDocument);
    }
}
