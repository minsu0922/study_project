package project.study.study_project.llm.service;

import project.study.study_project.global.event.ReviewCompleted;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import project.study.study_project.llm.support.FindingList;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.document.dto.DocumentDetailResponse;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.SearchKeyword;
import project.study.study_project.global.common.Texts;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.llm.client.ClaudeDocumentFactChecker;
import project.study.study_project.llm.client.FactCheckFinding;
import project.study.study_project.llm.dto.DraftFactFinding;
import project.study.study_project.llm.dto.DraftReaderFinding;
import project.study.study_project.llm.dto.PolishResults;
import project.study.study_project.llm.client.ReaderFinding;
import project.study.study_project.llm.support.ProblemTypeHints;
import project.study.study_project.llm.support.SuggestionZones;
import project.study.study_project.llm.support.TextSpans;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.domain.DraftStatus;
import project.study.study_project.llm.domain.GeneratedDocumentDraft;
import project.study.study_project.llm.dto.LlmDocumentDraftResponse;
import project.study.study_project.llm.repository.GeneratedDocumentDraftRepository;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.support.DraftCheck;
import project.study.study_project.llm.support.DocumentDraftValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * 개념 문서 초안 검수 서비스 — docs/15 (1단계-B).
 *
 * <p>전체 흐름: 흡수({@link DocumentImportService}가 커밋된 JSON을 PENDING 초안으로 저장) →
 * 검수(자동 검증 결과를 보고 관리자가 승인/거절) → 승인 시 정식 {@code document} 등록.
 *
 * <p><b>가장 중요한 결정 — 승인은 {@link AdminDocumentService#create}를 재사용</b>한다.
 * 문제 쪽({@link LlmProblemService})과 완전히 같은 원칙이다. 문서 등록에는 slug 중복 검사,
 * 태그 find-or-create, 캐시 무효화가 딸려 있는데, 여기서 문서를 직접 저장하면 그 셋을 전부
 * 다시 구현해야 한다. 그리고 언젠가 한쪽만 고쳐진다 — 예를 들어 나중에 문서 등록에
 * 검색 색인 갱신이 추가되면, <b>AI가 승인한 문서만 검색에 안 잡히는</b> 버그가 된다.
 *
 * <p><b>왜 문제 서비스와 합치지 않았나.</b> 둘은 "초안을 승인한다"는 겉모습만 같고 알맹이가
 * 다르다 — 문제는 유형별 보기 규약을 검증하고, 문서는 절 구성과 HTML 태그를 본다.
 * 공통 부모로 묶으면 상속 계층은 생기는데 정작 공유되는 코드는 상태 전이 서너 줄뿐이라
 * 얻는 것보다 읽기 어려워지는 쪽이 크다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmDocumentService {

    private final GeneratedDocumentDraftRepository draftRepository;

    /** 짝 편 제목 대조용 — 이미 승인돼 사이트에 떠 있는 쪽이 맞춰야 할 대상이다. */
    private final DocumentRepository documentRepository;

    private final AdminDocumentService adminDocumentService;
    private final ObjectMapper objectMapper;

    /** 검수가 끝났음을 알린다 — 스냅샷 내보내기가 커밋 뒤에 듣는다({@link ReviewCompleted}). */
    private final ApplicationEventPublisher events;

    /** 초안 응답의 분야 표기 이름 — 관리 화면이 고친 이름을 그대로 싣는다(Task 4). */
    private final DomainCatalog domainCatalog;
    /** 검수함에서 고친 본문을 배치 파일에도 옮긴다. 문제 배치는 DB가 아니라 그 파일을 읽는다. */
    private final DocumentFileSync documentFileSync;
    /** 승인할 때 초안의 주제가 아직 있는지 본다. 없는 id를 문서에 옮기면 외래키에서 막힌다. */
    private final TopicQueueItemRepository topicQueueItemRepository;

    /* ── 흡수(저장) ───────────────────────────────────────────── */

    /**
     * 생성된 문서 하나를 PENDING 초안으로 저장한다 — <b>초안이 들어오는 유일한 입구</b>.
     *
     * <p>여기서 검증을 하지 <b>않는</b> 것이 핵심 판단이다. 문제 쪽({@code saveDrafts})은 규약을
     * 어긴 항목을 저장 단계에서 버리는데, 문서는 반대로 <b>일단 다 받아 둔다</b>. 이유는 셋이다.
     * <ul>
     *   <li>문서는 하루 한 편이라, 버리면 그날 결과가 <b>0건</b>이 된다. 5개 중 1개를 버리는
     *       문제와는 손실의 크기가 다르다.
     *   <li>검증에 걸린 문서도 <b>왜 걸렸는지 보는 것 자체가 정보</b>다 — 프롬프트를 어떻게
     *       고쳐야 할지는 걸린 실물을 봐야 알 수 있다. 조용히 버리면 그 신호가 사라진다.
     *   <li>검증 규칙은 아직 실물 두 편을 보고 만든 초기 버전이다. 규칙이 틀렸을 때
     *       저장 단계에서 버렸으면 <b>되돌릴 원본이 없다</b>(파일은 남지만 이미 흡수 완료 도장이 찍힌다).
     * </ul>
     * 대신 승인 시점에 BLOCKING을 막으므로, 잘못된 문서가 정식으로 올라가는 일은 없다.
     *
     * @param model 초안에 기록할 모델 ID — 파일에 적힌 <b>생성 당시</b>의 값을 넘긴다
     *              (현재 설정값을 쓰면 모델 교체 후 흡수한 옛 파일이 새 모델로 둔갑한다)
     */
    @Transactional
    public GeneratedDocumentDraft saveDraft(DomainCode domain, GeneratedDocumentItem item, String model) {
        GeneratedDocumentDraft draft = GeneratedDocumentDraft.pending(
                domain,
                truncate(trimToEmpty(item.title()), 200),
                truncate(trimToEmpty(item.slug()), 150),
                item.contentMd(),
                writeTagsJson(item.tags()),
                model);

        // 걸린 항목을 흡수 시점에 로그로 남긴다 — 관리자 화면을 열기 전에도
        // "오늘 것은 뭔가 이상하다"를 알 수 있어야 프롬프트 개선이 미뤄지지 않는다.
        List<DraftCheck> checks =
                DocumentDraftValidator.validate(draft.getTitle(), draft.getSlug(), draft.getContentMd());
        if (!checks.isEmpty()) {
            log.warn("문서 초안 검증 지적 {}건 — \"{}\": {}", checks.size(), draft.getTitle(),
                    checks.stream().map(DraftCheck::message).toList());
        }
        return draftRepository.save(draft);
    }

    /* ── 검수(목록·승인·거절) ─────────────────────────────────── */

    /** 초안 목록 — 기본 PENDING, 오래된 순. 각 건에 자동 검증 결과가 함께 실린다. */
    @Transactional(readOnly = true)
    public PageResponse<LlmDocumentDraftResponse> getDrafts(DraftStatus status, Pageable pageable) {
        return getDrafts(status, null, pageable);
    }

    /** @param q 제목 검색어. 비면 거르지 않는다 */
    @Transactional(readOnly = true)
    public PageResponse<LlmDocumentDraftResponse> getDrafts(DraftStatus status, String q, Pageable pageable) {
        DraftStatus target = status != null ? status : DraftStatus.PENDING;
        return PageResponse.from(draftRepository
                .findForReview(target, SearchKeyword.likePattern(q), pageable).map(this::toResponse));
    }

    /** 관리자 대시보드 배지용 — 문서 검수 대기 건수. */
    @Transactional(readOnly = true)
    public long pendingCount() {
        return draftRepository.countByStatus(DraftStatus.PENDING);
    }

    /**
     * 승인 — 초안을 정식 문서로 등록한다.
     *
     * <p><b>검증을 승인 시점에 다시 돌리는 이유</b>: 흡수 때 계산한 결과를 저장해 두지 않기
     * 때문이다(엔티티 주석 참고). 규칙을 고치면 이미 대기 중인 초안에도 <b>즉시</b> 새 규칙이
     * 적용되어야 하는데, 저장해 뒀다면 옛 판정이 그대로 남아 "화면엔 경고가 없는데 승인은
     * 막히는" 어긋남이 생긴다.
     *
     * <p>slug 중복(DOC_002)은 여기서 검사하지 않는다 — {@code AdminDocumentService.create}가
     * 이미 검사하고 409를 던진다. 두 곳에서 보면 언젠가 한쪽만 고쳐진다.
     */
    @Transactional
    public DocumentDetailResponse approve(Long draftId) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        // 상태 검사를 등록 "전"에 한다 — 등록부터 하면 승인 버튼 두 번 누르기가
        // 문서를 이중 등록한 뒤에야 실패한다(같은 트랜잭션이라 롤백되지만 순서가 어색하다).
        if (draft.getStatus() != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }

        List<DraftCheck> checks =
                DocumentDraftValidator.validate(draft.getTitle(), draft.getSlug(), draft.getContentMd());
        if (DocumentDraftValidator.hasBlocking(checks)) {
            // 무엇에 걸렸는지 메시지로 함께 준다 — "승인할 수 없습니다"만 나오면
            // 검수자는 화면을 새로고침해 가며 이유를 찾아야 한다.
            String reasons = checks.stream()
                    .filter(DraftCheck::isBlocking)
                    .map(DraftCheck::message)
                    .reduce((a, b) -> a + " / " + b)
                    .orElse("");
            throw new BusinessException(ErrorCode.LLM_005, "승인 불가: " + reasons);
        }
        // AI 사실 검수 지적은 하나씩 처리해야 승인한다(2026-11-13). 지적이 그대로 남은 채 승인돼
        // 진짜 오류가 사이트에 남은 일이 있었다. 검수를 못 돌린 초안(목록 없음)은 막지 않는다
        long open = openFactFindings(draft);
        if (open > 0) {
            throw new BusinessException(ErrorCode.LLM_005,
                    "승인 불가: 처리하지 않은 AI 지적이 %d건 있어요. 「고침」이나 「헛경보」로 처리하세요.".formatted(open));
        }

        // 같은 주제·같은 slug 문서가 있으면 그 문서를 바꾼다 — 한 편만 다시 만든 초안이다(--edition, SR #204).
        // 지우고 넣으면 코스 단계·문제 연결이 끊긴다. 주제가 다르거나 모르면 지금처럼 slug 중복(409)으로 막는다
        var existing = documentRepository.findBySlug(draft.getSlug())
                .filter(doc -> draft.getTopicId() != null && draft.getTopicId().equals(doc.getTopicId()));
        AdminDocumentRequest request = new AdminDocumentRequest(
                draft.getDomain(), draft.getTitle(), draft.getSlug(), draft.getContentMd(),
                // 새 문서의 source는 비워 둔다. AI에게 출처를 적게 하면 그럴듯한 가짜 URL을 지어내기
                // 때문에 애초에 생성 스키마에 넣지 않았다(GeneratedDocumentItem 주석).
                existing.map(Document::getSource).orElse(null),
                readTags(draft.getTagsJson()));
        DocumentDetailResponse created = existing.isPresent()
                ? adminDocumentService.update(existing.get().getId(), request)
                : adminDocumentService.create(request);

        Long topicId = draft.getTopicId();
        if (topicId != null && topicQueueItemRepository.existsById(topicId)) {
            documentRepository.findById(created.id()).ifPresent(doc -> doc.linkTopic(topicId));
        }

        draft.approve(created.id()); // 엔티티도 같은 규칙을 방어(이중 안전장치)
        log.info("문서 초안 승인: \"{}\" → document#{}", draft.getTitle(), created.id());
        events.publishEvent(ReviewCompleted.document());
        return created;
    }

    @Transactional
    public void reject(Long draftId, String reason) {
        findDraft(draftId).reject(truncate(Texts.trimToNull(reason), 500));
        // 거절하면 배치의 "쓰지 마라" 목록(rejectedSlugs)이 늘어난다 — 스냅샷을 다시 찍어야
        // 그 문서를 근거로 사흘 치 문제가 만들어지는 것을 막을 수 있다.
        events.publishEvent(ReviewCompleted.document());
    }

    /**
     * 복구 — 거절한 문서 초안을 검수 대기로 되돌린다.
     *
     * <p>규칙은 엔티티에 있다({@link GeneratedDocumentDraft#restore()}). 문서 쪽에서 한 가지 더
     * 기억할 것: 복구하면 배치의 "쓰지 마라" 목록({@code rejectedSlugs})에서도 빠지므로
     * <b>그 문서로 다시 문제가 만들어질 수 있다</b>. 스냅샷 파일은 이 트랜잭션이 커밋된 직후
     * 갱신되고({@link ReviewCompleted}), 사용자가 커밋해야 배치에 반영된다.
     */
    @Transactional
    public void restore(Long draftId) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        draft.restore();
        log.info("문서 초안 복구: \"{}\" — 검수 대기로 되돌림 (배치가 다시 근거로 쓸 수 있게 됨)",
                draft.getTitle());
        events.publishEvent(ReviewCompleted.document());
    }

    private GeneratedDocumentDraft findDraft(Long id) {
        return draftRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LLM_001));
    }

    /* ── 짝 편 대조 ───────────────────────────────────────────── */

    /**
     * 짝이 되는 편과 <b>제목이 같은지</b> 대조해 다르면 경고 한 줄을 얹는다(2026-09-04).
     *
     * <p><b>왜 이 검사가 필요한가.</b> 두 편은 제목이 글자까지 같아야 한다 — 화면에서 편을
     * 가르는 것은 제목이 아니라 배지이고, 제목이 갈리면 목록에서 두 편이 <b>남남으로 보인다</b>.
     * 프롬프트와 user 메시지가 둘 다 "입문편 제목을 그대로 쓰라"고 시키지만, 그건 지시일 뿐
     * <b>어겨도 아무것도 막지 않는다</b>. 실제로 2026-09-07 실물 한 쌍이 제목이 다른 채로
     * 검수함에 들어와 있는데, 화면에는 아무 표시도 뜨지 않는다.
     *
     * <p><b>왜 검증기가 아니라 여기인가.</b> {@link DocumentDraftValidator}는 문자열만 보는
     * 순수 함수다. 짝을 찾으려면 DB가 필요한데, 그걸 물리는 순간 30개가 넘는 단위 테스트가
     * 전부 스프링을 띄워야 한다. 얻는 것에 비해 치르는 값이 크다.
     *
     * <p><b>왜 차단이 아니라 경고인가.</b> 제목이 다른 두 편도 글 자체는 멀쩡히 읽힌다.
     * 잃는 것은 목록에서 묶여 보이는 것뿐이고, 검수자가 승인 화면에서 제목을 고쳐 넣으면
     * 그 자리에서 끝난다 — 사람이 판단해 고칠 수 있는 것은 경고라는 {@link DraftCheck} 기준 그대로다.
     *
     * <p>정식 문서를 초안보다 먼저 보는 이유: 승인된 쪽이 이미 <b>사이트에 떠 있는 제목</b>이라,
     * 맞춰야 할 대상이 그쪽이다. 초안만 있으면(대개 두 편이 같은 날 함께 들어온 경우)
     * 가장 최근 것을 쓴다.
     */
    private List<DraftCheck> withPairingCheck(GeneratedDocumentDraft draft, List<DraftCheck> checks) {
        String counterpartSlug = DocumentEditions.counterpartSlugOf(draft.getSlug());
        if (counterpartSlug == null) {
            return checks;
        }

        String counterpartTitle = documentRepository.findTitleBySlug(counterpartSlug)
                .orElseGet(() -> draftRepository.findPairableTitlesBySlug(counterpartSlug).stream()
                        .findFirst().orElse(null));
        // 짝이 아예 없으면 조용히 지나간다. 2026-09-03 이전 문서는 한 편짜리이고,
        // 없는 짝을 두고 "제목이 다르다"고 할 수는 없다(DocumentEditions 주석의 같은 판단).
        if (counterpartTitle == null || counterpartTitle.equals(draft.getTitle())) {
            return checks;
        }

        // 원본 목록은 List.of()로 만들어져 불변일 수 있다. 새 목록에 담아 돌려준다.
        List<DraftCheck> merged = new ArrayList<>(checks);
        merged.add(DraftCheck.warning(
                "짝이 되는 %s과 제목이 다릅니다(\"%s\"). 두 편은 제목이 같아야 목록에서 한 주제로 묶입니다."
                        .formatted(DocumentEditions.labelOf(counterpartSlug), counterpartTitle)));
        return merged;
    }

    /* ── 변환 ─────────────────────────────────────────────────── */

    /**
     * 초안 → 응답 DTO.
     *
     * <p><b>자동 검증은 PENDING일 때만 돌린다.</b> 검증의 목적은 오직 하나 —
     * "이걸 승인해도 되는가"를 사람보다 먼저 판정하는 것이다. 이미 승인/거절이 끝난 초안에는
     * 판정할 것이 없다. 그런데도 매번 다시 검증하면 <b>과거 기록에 지금 기준을 소급 적용</b>하게 된다.
     *
     * <p>실제로 그 일이 났다(2026-08-15). 문서 프롬프트를 고치면서 필수 절에
     * {@code ## 무엇인가}·{@code ## 언제 깨지는가}를 추가했더니, 그 전에 <b>이미 승인해서
     * 사이트에 정상적으로 올라가 있는</b> 초안 2편이 검수 화면에서 빨간 "승인 불가"를 달고 나왔다.
     * 승인 버튼도 없는 카드에 승인 불가가 떠 있으니 읽을 수 있는 뜻이 없고, 빨간 상자가 늘
     * 떠 있으면 <b>진짜 차단이 왔을 때도 그러려니 하게 된다</b> — 경고의 값어치가 0이 되는 길이다.
     *
     * <p>대안으로 초안 본문을 새 기준에 맞게 고쳐 쓰는 것도 검토했지만 버렸다. 초안 테이블은
     * <b>모델이 그날 실제로 내놓은 것의 기록</b>이라, 나중에 "프롬프트를 바꿨더니 결과가 어떻게
     * 달라졌나"를 되짚는 유일한 근거다. 거절 사유를 지우지 않고 남겨 두는 것과 같은 이유다.
     */
    private LlmDocumentDraftResponse toResponse(GeneratedDocumentDraft d) {
        List<DraftCheck> checks = d.getStatus() == DraftStatus.PENDING
                ? withPairingCheck(d, DocumentDraftValidator.validate(
                        d.getTitle(), d.getSlug(), d.getContentMd()))
                : List.of();
        return new LlmDocumentDraftResponse(
                d.getId(), d.getDomain(), domainCatalog.displayName(d.getDomain()),
                d.getTitle(), d.getSlug(), d.getContentMd(), readTags(d.getTagsJson()),
                d.getContentMd() == null ? 0 : d.getContentMd().length(),
                d.getStatus(), d.getModel(), d.getRejectReason(), d.getApprovedDocumentId(),
                d.getCreatedAt(), d.getReviewedAt(),
                checks, DocumentDraftValidator.hasBlocking(checks), readFactFindings(d), readReaderFindings(d),
                readPolishResult(d), ProblemTypeHints.of(d.getContentMd()));
    }

    /** 저장된 교정 교열 결과를 읽는다. 안 돌렸으면 {@code null}. 읽다 실패해도 {@code null} — 검수 화면은 열려야 한다 */
    private PolishResults.Edition readPolishResult(GeneratedDocumentDraft d) {
        if (d.getPolishResultJson() == null) {
            return null;
        }
        try {
            return objectMapper.readValue(d.getPolishResultJson(), PolishResults.Edition.class);
        } catch (JsonProcessingException e) {
            log.warn("문서 초안 #{}의 교정 교열 결과를 읽지 못함: {}", d.getId(), e.getMessage());
            return null;
        }
    }

    /** 검수 화면(나란히 검수)이 초안 하나를 받는다. */
    @Transactional(readOnly = true)
    public LlmDocumentDraftResponse getDraft(Long id) {
        return toResponse(findDraft(id));
    }

    /**
     * 저장된 독자 점검 지적을 화면용으로 읽는다. 안 돌렸으면 {@code null}.
     * 읽다 실패해도 {@code null}로 넘긴다 — 지적 한 칸 때문에 검수 화면 전체가 안 열리면 안 된다.
     */
    private List<LlmDocumentDraftResponse.ReaderFindingView> readReaderFindings(GeneratedDocumentDraft d) {
        if (d.getReaderFindingsJson() == null) {
            return null;
        }
        try {
            return storedReaderFindingsOf(d).stream().map(f -> readerView(d.getContentMd(), f)).toList();
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("문서 초안 #{}의 독자 점검 지적을 읽지 못함: {}", d.getId(), e.getMessage());
            return null;
        }
    }

    private static LlmDocumentDraftResponse.ReaderFindingView readerView(String content, DraftReaderFinding stored) {
        ReaderFinding f = stored.finding();
        ReaderFinding.Suggestion s = f.suggestion();
        ReaderFinding.Op op = s == null || s.op() == null ? ReaderFinding.Op.NEED_HUMAN : s.op();
        boolean acceptable = stored.status() == DraftReaderFinding.Status.OPEN && op != ReaderFinding.Op.NEED_HUMAN
                && TextSpans.locateOnce(content, s.target())
                .filter(at -> !SuggestionZones.forbidden(content, at[0], at[1], s.op(), s.text())).isPresent();
        return new LlmDocumentDraftResponse.ReaderFindingView(
                f.kind() == null ? null : f.kind().name(), f.kind() == ReaderFinding.Kind.REPEAT ? "되풀이" : "막힘",
                f.type() == null ? null : f.type().name(), readerTypeLabel(f.type()),
                f.weight() == null ? null : f.weight().name(), f.section(), f.quote(), f.earlier(), f.reason(),
                op.name(), s == null ? "" : s.target(), s == null ? "" : s.text(), s == null ? "" : s.note(),
                acceptable, stored.status() == DraftReaderFinding.Status.OPEN ? paragraphOf(content, f.quote()) : null,
                stored.resolution(), stored.status().name());
    }

    private static String readerTypeLabel(ReaderFinding.Type type) {
        if (type == null) {
            return "지적";
        }
        return switch (type) {
            case UNDEFINED_TERM -> "풀지 않은 말";
            case UNCLEAR_SENTENCE -> "안 잡히는 문장";
            case SKIPPED_STEP -> "건너뛴 단계";
            case ANALOGY -> "비유";
            case FIGURE -> "그림·표";
            case NUMBER_MISMATCH -> "수치 안 맞음";
            case REPEAT -> "되풀이";
        };
    }

    private List<DraftReaderFinding> storedReaderFindingsOf(GeneratedDocumentDraft d) throws JsonProcessingException {
        return objectMapper.readValue(d.getReaderFindingsJson(), new TypeReference<>() {
        });
    }

    private List<DraftReaderFinding> pendingReaderFindings(GeneratedDocumentDraft draft) {
        if (draft.getStatus() != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }
        return FindingList.read(objectMapper, draft.getReaderFindingsJson(), new TypeReference<>() {
        }, "독자 점검 지적");
    }

    /**
     * 독자 점검 제안을 수락한다(설계 2026-11-20 §4). target 자리만 제안대로 고치고 배치 파일도 함께 고친다.
     * 다른 제안을 먼저 수락해 문장이 바뀌었거나, 금지 자리이거나, 고친 뒤 검증에 새로 걸리면 받지 않는다.
     */
    @Transactional
    public LlmDocumentDraftResponse acceptReaderFinding(Long draftId, int findingIndex) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        List<DraftReaderFinding> findings = pendingReaderFindings(draft);
        DraftReaderFinding stored = FindingList.requireOpen(findings, findingIndex, DraftReaderFinding::resolution);
        ReaderFinding.Suggestion s = stored.finding().suggestion();
        if (s == null || s.op() == null || s.op() == ReaderFinding.Op.NEED_HUMAN) {
            throw new BusinessException(ErrorCode.COMMON_001, "사람 확인이 필요한 지적은 수락할 수 없어요. 넘김으로 처리하세요.");
        }
        String before = draft.getContentMd();
        int[] at = TextSpans.locateOnce(before, s.target())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_001, "제안한 문장이 본문에서 바뀌었어요."));
        if (SuggestionZones.forbidden(before, at[0], at[1], s.op(), s.text())) {
            throw new BusinessException(ErrorCode.COMMON_001, "제목·코드·그림·표·결론 상자는 제안으로 고치지 않아요.");
        }
        String old = before.substring(at[0], at[1]);
        String text = s.text() == null ? "" : s.text().strip();
        String after = switch (s.op()) {
            case REPLACE -> before.substring(0, at[0]) + text + before.substring(at[1]);
            case INSERT_AFTER -> before.substring(0, at[1]) + " " + text + before.substring(at[1]);
            case DELETE -> joinAround(before.substring(0, at[0]), before.substring(at[1]));
            case NEED_HUMAN -> throw new IllegalStateException("사람 확인 지적은 위에서 걸렀다");
        };
        if (blockingCount(draft, after) > blockingCount(draft, before)) {
            throw new BusinessException(ErrorCode.COMMON_001, "제안을 넣으면 문서 검증에 걸려요.");
        }
        String synced = documentFileSync.replaceContent(draft.getSlug(), before, after)
                .map(name -> "배치 파일 " + name + "도 고침")
                .orElse("배치 파일은 못 찾아 그대로");
        String changed = switch (s.op()) {
            case INSERT_AFTER -> oneLine(old) + " " + oneLine(text);
            case DELETE -> "(지움)";
            default -> oneLine(text);
        };
        String resolution = DraftReaderFinding.ACCEPTED_PREFIX
                + "「%s」 → 「%s」(%s)".formatted(oneLine(old), changed, synced);
        draft.resolveReaderFinding(after,
                FindingList.write(objectMapper, FindingList.resolve(findings, findingIndex, resolution)));
        log.info("문서 초안 #{}: 독자 점검 제안 수락({})", draft.getId(), s.op());
        return toResponse(draft);
    }

    /**
     * 독자 점검 지적이 가리킨 문단을 검수자가 쓴 글로 바꾼다. AI가 고칠 문장을 내지 못한 지적도 이 길로 처리한다.
     * 사람이 직접 쓴 글이라 금지 자리는 보지 않고, 문서 검증에 새로 걸리는 글만 받지 않는다.
     */
    @Transactional
    public LlmDocumentDraftResponse editReaderFinding(Long draftId, int findingIndex, String text) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        List<DraftReaderFinding> findings = pendingReaderFindings(draft);
        DraftReaderFinding stored = FindingList.requireOpen(findings, findingIndex, DraftReaderFinding::resolution);
        String before = draft.getContentMd();
        String paragraph = paragraphOf(before, stored.finding().quote());
        if (paragraph == null) {
            throw new BusinessException(ErrorCode.COMMON_001, "지적된 문장이 본문에 없어요. 이미 고친 문단이에요.");
        }
        String replaced = Texts.trimToNull(text);
        if (replaced == null) {
            throw new BusinessException(ErrorCode.COMMON_001, "고친 문단이 비어 있어요.");
        }
        if (replaced.equals(paragraph)) {
            throw new BusinessException(ErrorCode.COMMON_001, "바뀐 곳이 없어요. 고치지 않을 지적은 넘김으로 처리하세요.");
        }
        int at = before.indexOf(paragraph);
        String after = before.substring(0, at) + replaced + before.substring(at + paragraph.length());
        if (blockingCount(draft, after) > blockingCount(draft, before)) {
            throw new BusinessException(ErrorCode.COMMON_001, "고친 글이 문서 검증에 걸려요.");
        }
        String synced = documentFileSync.replaceContent(draft.getSlug(), before, after)
                .map(name -> "배치 파일 " + name + "도 고침")
                .orElse("배치 파일은 못 찾아 그대로");
        String resolution = DraftReaderFinding.EDITED_PREFIX
                + "「%s」 → 「%s」(%s)".formatted(oneLine(paragraph), oneLine(replaced), synced);
        draft.resolveReaderFinding(after,
                FindingList.write(objectMapper, FindingList.resolve(findings, findingIndex, resolution)));
        log.info("문서 초안 #{}: 독자 점검 지적 직접 수정", draft.getId());
        return toResponse(draft);
    }

    /** 독자 점검 지적을 넘긴다. 본문은 그대로다. 이유는 적어도 되고 안 적어도 된다. */
    @Transactional
    public LlmDocumentDraftResponse dismissReaderFinding(Long draftId, int findingIndex, String note) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        List<DraftReaderFinding> findings = pendingReaderFindings(draft);
        FindingList.requireOpen(findings, findingIndex, DraftReaderFinding::resolution);
        String why = Texts.trimToNull(note);
        String resolution = why == null ? DraftReaderFinding.DISMISSED_PREFIX
                : DraftReaderFinding.DISMISSED_PREFIX + ": " + oneLine(why);
        draft.resolveReaderFinding(draft.getContentMd(),
                FindingList.write(objectMapper, FindingList.resolve(findings, findingIndex, resolution)));
        return toResponse(draft);
    }

    /** 문장을 지운 자리의 공백을 정리한다. 앞뒤 공백이 겹치면 하나만 남기고, 줄 끝이면 공백을 떼어 낸다. */
    private static String joinAround(String head, String tail) {
        String h = head.endsWith(" ") ? head.stripTrailing() : head;
        if (tail.isEmpty() || tail.startsWith("\n") || tail.startsWith("\r")) {
            return h + tail;
        }
        String t = tail.startsWith(" ") ? tail.stripLeading() : tail;
        boolean hadSpace = head.endsWith(" ") || tail.startsWith(" ");
        return hadSpace && !h.isEmpty() && !h.endsWith("\n") ? h + " " + t : h + t;
    }

    private static long blockingCount(GeneratedDocumentDraft d, String content) {
        return DocumentDraftValidator.validate(d.getTitle(), d.getSlug(), content).stream()
                .filter(c -> c.severity() == DraftCheck.Severity.BLOCKING).count();
    }

    /**
     * 저장된 사실 검수 지적을 화면용으로 읽는다. 검수를 안 돌렸으면 {@code null}.
     * 읽다 실패해도 {@code null}로 넘긴다 — 지적 한 칸 때문에 검수 목록 전체가 안 열리면 안 된다.
     */
    private List<LlmDocumentDraftResponse.FactFinding> readFactFindings(GeneratedDocumentDraft d) {
        if (d.getFactFindingsJson() == null) {
            return null;
        }
        try {
            return storedFactFindingsOf(d).stream()
                    .map(f -> new LlmDocumentDraftResponse.FactFinding(
                            f.kind() == null ? null : f.kind().name(), factKindLabel(f.kind()),
                            f.confidence() == FactCheckFinding.Confidence.HIGH,
                            f.quote(), f.reason(), f.correction(), f.sourceUrl() == null ? "" : f.sourceUrl(),
                            f.resolution() == null ? paragraphOf(d.getContentMd(), f.quote()) : null,
                            factAcceptable(d.getContentMd(), f), f.resolution(), f.status().name()))
                    .toList();
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("문서 초안 #{}의 사실 검수 지적을 읽지 못함: {}", d.getId(), e.getMessage());
            return null;
        }
    }

    /** 미처리이고, 바로잡은 문장이 있고, 지적 문장을 한 곳으로 찾았고, 금지 자리가 아니면 수락할 수 있다. */
    private static boolean factAcceptable(String content, DraftFactFinding f) {
        if (f.status() != DraftFactFinding.Status.OPEN || Texts.trimToNull(f.correction()) == null
                || ClaudeDocumentFactChecker.normalize(f.correction())
                .contains(ClaudeDocumentFactChecker.normalize(f.quote()))) {
            return false;
        }
        return TextSpans.locateOnce(content, f.quote())
                .filter(at -> !SuggestionZones.forbidden(content, at[0], at[1], ReaderFinding.Op.REPLACE, f.correction()))
                .isPresent();
    }

    /** 사실 검수 지적의 바로잡은 문장을 수락한다. 지적된 문장 자리만 바꾸고 배치 파일도 함께 고친다. */
    @Transactional
    public LlmDocumentDraftResponse acceptFactFinding(Long draftId, int findingIndex) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        if (draft.getStatus() != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }
        List<DraftFactFinding> findings = FindingList.read(objectMapper, draft.getFactFindingsJson(),
                new TypeReference<>() {
                }, "사실 검수 지적");
        DraftFactFinding finding = FindingList.requireOpen(findings, findingIndex, DraftFactFinding::resolution);
        String before = draft.getContentMd();
        if (!factAcceptable(before, finding)) {
            throw new BusinessException(ErrorCode.COMMON_001, "이 제안은 본문에 바로 넣을 수 없어요. 문단을 직접 고치세요.");
        }
        int[] at = TextSpans.locateOnce(before, finding.quote()).orElseThrow();
        String text = finding.correction().strip();
        String after = before.substring(0, at[0]) + text + before.substring(at[1]);
        if (blockingCount(draft, after) > blockingCount(draft, before)) {
            throw new BusinessException(ErrorCode.COMMON_001, "제안을 넣으면 문서 검증에 걸려요.");
        }
        String synced = documentFileSync.replaceContent(draft.getSlug(), before, after)
                .map(name -> "배치 파일 " + name + "도 고침")
                .orElse("배치 파일은 못 찾아 그대로");
        String resolution = "제안 수락(%s): 「%s」 → 「%s」".formatted(synced, oneLine(before.substring(at[0], at[1])), oneLine(text));
        draft.resolveFactFinding(after,
                FindingList.write(objectMapper, FindingList.resolve(findings, findingIndex, resolution)));
        log.info("문서 초안 #{}: 사실 검수 제안 수락", draft.getId());
        return toResponse(draft);
    }

    /** 미처리 지적 수. 검수를 안 돌렸으면 0이다. 저장된 목록을 못 읽으면 막지 않고 0으로 본다. */
    private long openFactFindings(GeneratedDocumentDraft d) {
        if (d.getFactFindingsJson() == null) {
            return 0;
        }
        try {
            return storedFactFindingsOf(d).stream().filter(f -> f.status() == DraftFactFinding.Status.OPEN).count();
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("문서 초안 #{}의 사실 검수 지적을 읽지 못해 승인 검사에서 건너뜀: {}", d.getId(), e.getMessage());
            return 0;
        }
    }

    private List<DraftFactFinding> storedFactFindingsOf(GeneratedDocumentDraft d) throws JsonProcessingException {
        return objectMapper.readValue(d.getFactFindingsJson(), new TypeReference<>() {
        });
    }

    /**
     * 사실 검수 지적을 처리한다(docs/22 §3.1). {@code text}가 있으면 지적된 문장이 든 문단을 그 글로
     * 바꾸고, 없으면 "고치지 않음"으로만 남긴다. 어느 쪽이든 지적에 처리 기록이 남는다.
     *
     * <p>문장이 아니라 문단을 바꾸는 이유: 지적의 인용은 강조·백틱을 걷어 낸 글이라 본문에서
     * 글자 그대로 안 찾아질 때가 많다. 문단은 본문의 마크다운 원문 그대로라 바꿀 자리가 정확하다.
     */
    public LlmDocumentDraftResponse resolveFactFinding(Long draftId, int findingIndex, String text) {
        return resolveFactFinding(draftId, findingIndex, text, null);
    }

    /**
     * @param text 고친 문단. 있으면 「고침」이다 — 지적받은 문장이 고친 글에 그대로 남으면 받지 않는다
     * @param note 헛경보 이유. {@code text}가 없으면 「헛경보」이고 이유가 반드시 있어야 한다
     */
    @Transactional
    public LlmDocumentDraftResponse resolveFactFinding(Long draftId, int findingIndex, String text, String note) {
        GeneratedDocumentDraft draft = findDraft(draftId);
        if (draft.getStatus() != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }
        List<DraftFactFinding> findings = FindingList.read(objectMapper, draft.getFactFindingsJson(),
                new TypeReference<>() {
                }, "사실 검수 지적");
        DraftFactFinding finding = FindingList.requireOpen(findings, findingIndex, DraftFactFinding::resolution);

        String content = draft.getContentMd();
        String resolution;
        if (text == null) {
            // 이유를 남겨야 AI가 무엇을 자주 헛짚는지 모아 볼 수 있다
            String why = Texts.trimToNull(note);
            if (why == null) {
                throw new BusinessException(ErrorCode.COMMON_001, "헛경보로 처리하려면 왜 틀린 지적인지 한 줄을 적어 주세요.");
            }
            resolution = DraftFactFinding.FALSE_ALARM_PREFIX + oneLine(why);
        } else {
            String paragraph = paragraphOf(content, finding.quote());
            if (paragraph == null) {
                throw new BusinessException(ErrorCode.COMMON_001, "지적된 문장이 본문에 없어요. 이미 고친 문단이에요.");
            }
            String replaced = text.strip();
            if (replaced.isEmpty()) {
                throw new BusinessException(ErrorCode.COMMON_001, "고친 문단이 비어 있어요.");
            }
            if (ClaudeDocumentFactChecker.normalize(replaced).contains(ClaudeDocumentFactChecker.normalize(finding.quote()))) {
                throw new BusinessException(ErrorCode.COMMON_001,
                        "지적받은 문장이 고친 문단에 그대로 남아 있어요. 문장을 고치거나, 지적이 틀렸으면 헛경보로 처리하세요.");
            }
            int at = content.indexOf(paragraph);
            String before = content;
            content = content.substring(0, at) + replaced + content.substring(at + paragraph.length());
            // 어느 파일을 고쳤는지 기록에 남긴다. 검수자가 그 파일을 커밋해야 배치에 반영된다
            String synced = documentFileSync.replaceContent(draft.getSlug(), before, content)
                    .map(name -> "배치 파일 " + name + "도 고침")
                    .orElse("배치 파일은 못 찾아 그대로");
            resolution = "직접 수정(%s): 「%s」 → 「%s」".formatted(synced, oneLine(paragraph), oneLine(replaced));
        }
        draft.resolveFactFinding(content,
                FindingList.write(objectMapper, FindingList.resolve(findings, findingIndex, resolution)));
        log.info("문서 초안 #{}: 사실 검수 지적 처리({})", draft.getId(), text == null ? "헛경보" : "고침");
        return toResponse(draft);
    }

    /**
     * 지적된 문장이 든 문단(마크다운 원문 그대로). 본문에서 사라졌으면 {@code null}.
     * 한 줄 안에 있으면 그 줄만 준다 — 빈 줄로만 나누면 바로 위 제목 줄이나 이웃 목록 항목까지 딸려 온다.
     */
    static String paragraphOf(String contentMd, String quote) {
        String q = ClaudeDocumentFactChecker.normalize(quote);
        if (contentMd == null || q.isEmpty()) {
            return null;
        }
        for (String line : contentMd.split("\\R")) {
            if (ClaudeDocumentFactChecker.normalize(line).contains(q)) {
                return line.strip();
            }
        }
        for (String paragraph : contentMd.split("\\n\\s*\\n")) {
            if (ClaudeDocumentFactChecker.normalize(paragraph).contains(q)) {
                return paragraph.strip();
            }
        }
        return null;
    }

    private static String oneLine(String s) {
        return s.replaceAll("\\s*\\R\\s*", " ");
    }

    private static String factKindLabel(FactCheckFinding.Kind kind) {
        if (kind == null) {
            return "지적";
        }
        return switch (kind) {
            case FACT_ERROR -> "사실 오류";
            case INTERNAL_MISMATCH -> "문서 안 어긋남";
            case CODE_MISMATCH -> "코드와 설명 어긋남";
            case UNDEFINED_TERM -> "풀지 않은 용어";
        };
    }

    private String writeTagsJson(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(tags);
        } catch (JsonProcessingException e) {
            // 문자열 목록 직렬화는 실패할 수 없는 경로다 — 도달하면 버그
            throw new IllegalStateException("태그 JSON 직렬화 실패", e);
        }
    }

    /**
     * 태그 JSON을 목록으로. 깨진 값이면 <b>예외 대신 빈 목록</b>을 준다.
     *
     * <p>여기서 예외를 던지면 초안 하나가 목록 조회 전체를 500으로 만든다 — 태그는 부가
     * 정보인데 그것 때문에 검수 화면이 통째로 안 열리는 것은 손해가 너무 크다.
     * 태그가 비면 검수자가 승인 후 문서 수정 화면에서 붙이면 된다.
     */
    private List<String> readTags(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.warn("태그 JSON을 읽지 못해 빈 목록으로 처리합니다: {}", json);
            return List.of();
        }
    }

    /* ── 문자열 도우미 ───────────────────────────────────────── */

    /**
     * 컬럼 길이를 넘는 값을 잘라 낸다.
     *
     * <p>제목 200자·slug 150자는 스키마 제약이라 넘치면 DB가 예외를 던지는데, 그 예외는
     * 파일 흡수 전체를 실패시킨다. 모델이 제목을 길게 쓴 것은 <b>검수자가 보고 고치면 되는</b>
     * 수준의 문제라, 통째로 버리는 것보다 잘라서라도 대기함에 올리는 편이 낫다.
     * (잘린 제목은 본문 H1과 달라지므로 제목 불일치 경고가 자동으로 뜬다 — 티가 난다.)
     */
    private String truncate(String s, int max) {
        return (s == null || s.length() <= max) ? s : s.substring(0, max);
    }

    private String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
