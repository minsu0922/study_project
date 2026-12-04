package project.study.study_project.document.service;

import project.study.study_project.revision.ContentRevisionService;
import project.study.study_project.revision.RevisionItem;
import project.study.study_project.revision.RevisionTarget;
import project.study.study_project.tag.domain.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import project.study.study_project.global.event.DocumentContentChanged;
import org.springframework.cache.Cache;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.dto.DocumentDetailResponse;
import project.study.study_project.document.dto.DocumentListItem;
import project.study.study_project.global.response.PageResponse;
import org.springframework.data.domain.Pageable;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.Texts;
import project.study.study_project.document.config.DocumentCacheConfig;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.tag.service.TagService;

/**
 * 관리자 문서 관리 — 등록/수정/삭제.
 *
 * <p>문제와 달리 목록/단건 조회 API를 따로 만들지 않았다: 공개 API(GET /api/documents)가
 * 이미 관리 화면에 필요한 모든 필드를 주기 때문(문서엔 "정답"처럼 숨길 것이 없다).
 * 같은 데이터에 API를 두 벌 만드는 건 유지보수 비용만 늘린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminDocumentService {

    private final DocumentRepository documentRepository;
    private final TagService tagService;
    private final CacheManager cacheManager; // 문서 캐시 무효화용 (로드맵 2, DocumentCacheConfig 참고)
    private final DomainCatalog domainCatalog; // 응답의 분야 표기 이름 — 관리자가 화면에서 고친 이름을 그대로(Task 4)
    private final DocumentService documentService;
    private final ContentRevisionService revisionService;
    /** 고친 본문을 배치 파일에도 옮기라는 사건을 낸다(DocumentContentChanged). */
    private final ApplicationEventPublisher events;

    /** 관리 화면 목록 — 내려 둔 문서 포함. */
    public PageResponse<DocumentListItem> list(Pageable pageable) {
        return list(null, pageable);
    }

    /** @param q 제목·본문 검색어(공개 목록과 같은 조건). 비면 거르지 않는다 */
    public PageResponse<DocumentListItem> list(String q, Pageable pageable) {
        return list(null, null, q, null, pageable);
    }

    /**
     * 관리 목록 — 문제 관리 목록처럼 필터를 함께 건다.
     *
     * @param tag    태그 하나. 비면 거르지 않는다
     * @param hidden true면 내린 문서만, false면 공개 문서만, null이면 둘 다
     */
    public PageResponse<DocumentListItem> list(DomainCode domain, String tag, String q, Boolean hidden,
                                               Pageable pageable) {
        return list(domain, tag, q, hidden, false, pageable);
    }

    /** @param figurePending true면 손그림 요청이 남은 문서만 */
    public PageResponse<DocumentListItem> list(DomainCode domain, String tag, String q, Boolean hidden,
                                               boolean figurePending, Pageable pageable) {
        return documentService.getDocumentsForAdmin(domain, tag, q, hidden, figurePending, pageable);
    }

    /** 태그 필터에 채울 이름 — 문서에 실제로 붙은 것만. */
    @Transactional(readOnly = true)
    public List<String> usedTagNames() {
        return documentRepository.findUsedTagNames();
    }

    /** 수정 폼 채우기용 단건. 공개 단건 API는 내려 둔 문서를 404로 막으므로 id로 따로 읽는다. */
    @Transactional(readOnly = true)
    public DocumentDetailResponse get(Long id) {
        Document document = findDocument(id);
        return DocumentDetailResponse.from(document, domainCatalog.displayName(document.getDomain()));
    }

    /**
     * 문서를 내리거나 다시 올린다. 짝 편의 캐시도 함께 비운다 —
     * 짝의 응답에 "이 문서로 가는 링크"가 실려 있어 한쪽만 비우면 죽은 링크가 10분 남는다.
     */
    @Transactional
    public void setHidden(Long id, boolean hidden) {
        Document document = findDocument(id);
        if (hidden) {
            document.hide();
        } else {
            document.show();
        }
        evictDocumentCache(document.getSlug(), DocumentEditions.counterpartSlugOf(document.getSlug()));
    }

    /** 문서 등록. slug는 URL 식별자라 중복이면 409(DOC_002). 태그는 find-or-create. */
    @Transactional
    public DocumentDetailResponse create(AdminDocumentRequest request) {
        requireRegisteredDomain(request.domain());
        if (documentRepository.existsBySlug(request.slug())) {
            throw new BusinessException(ErrorCode.DOC_002);
        }
        Document document = Document.create(
                request.domain(), request.title().trim(), request.slug(),
                request.contentMd(), Texts.trimToNull(request.source()),
                tagService.resolveTags(request.tags()));
        Document saved = documentRepository.save(document);
        // 등록에도 무효화가 필요해졌다(2026-09-03). 단건 응답이 "짝이 되는 편이 있는가"를 함께
        // 실어 나르기 때문이다 — 심화편을 지금 승인하면 이미 캐시된 입문편은 여전히
        // "짝 없음"으로 남아, 한쪽에서만 링크가 보이는 상태가 최대 10분(TTL)간 이어진다.
        evictDocumentCache(DocumentEditions.counterpartSlugOf(request.slug()));
        return DocumentDetailResponse.from(saved, domainCatalog.displayName(saved.getDomain()));
    }

    /**
     * 문서 수정 — 전체 교체 방식. slug를 바꾸는 경우에만 중복 검사(자기 자신과의 충돌 방지).
     *
     * <p>캐시 무효화: 조회 캐시의 키가 slug라서, <b>수정 전 slug와 수정 후 slug 둘 다</b> 지운다.
     * 옛 slug만 지우면 새 slug 캐시가 남을 일은 없지만(아직 캐시된 적 없음), slug가 바뀌는
     * 경우 옛 키를 안 지우면 "옛 주소로 들어가면 옛 내용이 10분간 살아있는" 유령이 남는다.
     * {@code @CacheEvict} 애너테이션 대신 코드로 지우는 이유: 애너테이션은 키를 하나만 지정할 수 있다.
     */
    @Transactional
    public DocumentDetailResponse update(Long id, AdminDocumentRequest request) {
        requireRegisteredDomain(request.domain());
        Document document = findDocument(id);
        String oldSlug = document.getSlug();
        if (!oldSlug.equals(request.slug()) && documentRepository.existsBySlug(request.slug())) {
            throw new BusinessException(ErrorCode.DOC_002);
        }
        // 고치기 전 모습을 먼저 적는다(V36). 중복 검사를 지난 뒤라 실패할 수정은 이력을 남기지 않는다.
        revisionService.snapshot(RevisionTarget.DOCUMENT, id, toRequest(document));
        document.update(request.domain(), request.title().trim(), request.slug(),
                request.contentMd(), Texts.trimToNull(request.source()),
                tagService.resolveTags(request.tags()));
        evictDocumentCache(oldSlug, request.slug(),
                DocumentEditions.counterpartSlugOf(oldSlug),
                DocumentEditions.counterpartSlugOf(request.slug()));
        events.publishEvent(new DocumentContentChanged(oldSlug, document.getSlug(), document.getTitle(),
                document.getContentMd()));
        return DocumentDetailResponse.from(document, domainCatalog.displayName(document.getDomain())); // 변경 감지로 커밋 시 UPDATE
    }

    /**
     * 문서 삭제. 문제와 달리 제한 없이 지운다 — 문서를 참조하는 제출 이력 같은 자식 데이터가 없고,
     * 태그 연결(document_tag)은 DDL의 ON DELETE CASCADE가 함께 정리한다. 캐시도 함께 무효화.
     */
    @Transactional
    public void delete(Long id) {
        Document document = findDocument(id);
        documentRepository.delete(document);
        revisionService.deleteAll(RevisionTarget.DOCUMENT, id); // 외래 키가 없어 여기서 함께 지운다(V36)
        evictDocumentCache(document.getSlug(),
                DocumentEditions.counterpartSlugOf(document.getSlug()));
    }

    /* ── 수정 이력(V36) ─────────────────────────────────────────── */

    @Transactional(readOnly = true)
    public List<RevisionItem> revisions(Long id) {
        findDocument(id);
        return revisionService.list(RevisionTarget.DOCUMENT, id);
    }

    /** 옛 모습으로 되돌린다. {@link #update}로 넣으므로 캐시도 비워지고 지금 모습도 이력에 남는다. */
    @Transactional
    public DocumentDetailResponse restore(Long id, Long revisionId) {
        AdminDocumentRequest old = revisionService.read(RevisionTarget.DOCUMENT, id, revisionId,
                AdminDocumentRequest.class);
        return update(id, old);
    }

    private AdminDocumentRequest toRequest(Document d) {
        return new AdminDocumentRequest(d.getDomain(), d.getTitle(), d.getSlug(), d.getContentMd(),
                d.getSource(), d.getTags().stream().map(Tag::getName).toList());
    }

    /**
     * slug 키들의 문서 캐시를 지운다. Redis 장애로 실패해도 본 작업(수정/삭제)은 성공시킨다.
     *
     * <p><b>직접 try/catch가 필요한 이유(실제 겪은 버그)</b>: CacheConfig의 CacheErrorHandler는
     * {@code @Cacheable/@CacheEvict} <b>애너테이션 경유</b> 작업에만 적용된다. 이렇게 코드로
     * cache.evict()를 부르면 방화벽 밖이라 Redis 타임아웃이 그대로 500으로 터졌다.
     * 무효화가 실패해도 TTL(10분)이 안전망이므로 경고만 남기고 진행한다.
     */
    private void evictDocumentCache(String... slugs) {
        try {
            Cache cache = cacheManager.getCache(DocumentCacheConfig.DOCUMENT_CACHE);
            if (cache == null) {
                return;
            }
            for (String slug : slugs) {
                // 짝 slug는 null일 수 있다(꼬리만 남는 이상한 slug) — 그대로 넘기면 NPE다
                if (slug != null) {
                    cache.evict(slug);
                    // 단건 응답이 같은 주제의 세 편 목록을 싣는다. 개념편을 승인하면 심화편 캐시도 낡는다
                    DocumentEditions.topicSlugsOf(slug).forEach(cache::evict);
                }
            }
        } catch (RuntimeException e) {
            log.warn("문서 캐시 무효화 실패(TTL이 안전망) slugs={}: {}", String.join(",", slugs), e.getMessage());
        }
    }

    private Document findDocument(Long id) {
        return documentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.DOC_001));
    }

    /**
     * 저장 "전에" 분야가 실제로 등록돼 있는지 본다(5번 작업). DB 외래키(V20)가 최후의 방어선이지만
     * 그건 500(DataIntegrityViolationException)으로 나온다. 여기서 먼저 걸러야 사용자가 고칠 수
     * 있는 400이 나간다.
     */
    private void requireRegisteredDomain(DomainCode domain) {
        if (!domainCatalog.exists(domain)) {
            throw new BusinessException(ErrorCode.DOMAIN_003, "등록되지 않은 분야예요: " + domain);
        }
    }
}
