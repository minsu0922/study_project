package project.study.study_project.document.service;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.config.DocumentCacheConfig;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.dto.DocumentDetailResponse;
import project.study.study_project.document.dto.DocumentFacets;
import project.study.study_project.global.common.DomainCount;
import project.study.study_project.document.dto.DocumentListItem;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.domainsetting.support.DomainCatalog;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 문서 조회 서비스 — 목록(필터·페이징)과 단건(slug). API 스펙은 docs/03.
 *
 * <p>목록은 처음에 Specification + 엔티티 조회로 구현했다가 <b>로드맵 1에서 QueryDSL
 * DTO 프로젝션으로 교체</b>했다(태그 N+1 구조 제거 + 본문 미전송 — DocumentRepositoryImpl 주석,
 * 실측 수치는 docs/08). 서비스는 이제 조립 없이 리포지토리에 위임만 한다.
 */
@Service
@RequiredArgsConstructor
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DomainCatalog domainCatalog; // 응답의 분야 표기 이름 — 관리 화면이 고친 이름을 그대로(Task 4)

    /**
     * 문서 목록. 도메인·태그 필터는 선택. 본문은 제외한 요약 항목으로 페이지를 만든다.
     *
     * @param domain 도메인 필터(없으면 전체)
     * @param tags    태그명 필터(없으면 전체). 주어지면 <b>그 중 하나라도 달린</b> 문서를 반환(OR).
     * @param keyword 제목·본문에서 찾을 말(없거나 공백뿐이면 전체). 대소문자를 안 가린다.
     */
    @Transactional(readOnly = true)
    public PageResponse<DocumentListItem> getDocuments(DomainCode domain, List<String> tags,
                                                      String keyword, Pageable pageable) {
        return PageResponse.from(withEditions(withDomainLabels(
                documentRepository.searchListItems(domain, tags, keyword, false, pageable))));
    }

    /** 문서 목록 옆 기둥의 수 — 분야별·태그별. 공개 문서만 센다(목록과 같은 기준). */
    @Transactional(readOnly = true)
    public DocumentFacets getFacets() {
        return new DocumentFacets(
                documentRepository.countPublicByDomain().stream()
                        .map(r -> new DomainCount(r.getDomain().value(), r.getCnt())).toList(),
                documentRepository.countPublicByTag().stream()
                        .map(r -> new DocumentFacets.TagCount(r.getName(), r.getCnt())).toList());
    }

    /** 관리 화면 목록 — 내려 둔 문서까지 싣는다. 공개 목록과 갈라 둬야 내린 문서를 다시 올릴 수 있다. */
    @Transactional(readOnly = true)
    public PageResponse<DocumentListItem> getDocumentsIncludingHidden(String keyword, Pageable pageable) {
        return getDocumentsForAdmin(null, null, keyword, null, pageable);
    }

    /**
     * 관리 목록의 필터 넷. 공개 목록과 같은 쿼리에 "내림 상태" 조건만 더한다.
     *
     * @param hidden null이면 공개·내림 둘 다
     */
    @Transactional(readOnly = true)
    public PageResponse<DocumentListItem> getDocumentsForAdmin(DomainCode domain, String tag, String keyword,
                                                               Boolean hidden, Pageable pageable) {
        return getDocumentsForAdmin(domain, tag, keyword, hidden, false, pageable);
    }

    /** @param figurePending true면 손그림 요청이 남은 문서만(2026-11-15) */
    @Transactional(readOnly = true)
    public PageResponse<DocumentListItem> getDocumentsForAdmin(DomainCode domain, String tag, String keyword,
                                                               Boolean hidden, boolean figurePending,
                                                               Pageable pageable) {
        List<String> tags = tag == null || tag.isBlank() ? null : List.of(tag.trim());
        return PageResponse.from(withEditions(withDomainLabels(
                documentRepository.searchListItems(domain, tags, keyword, hidden, figurePending, pageable))));
    }

    /**
     * 이 페이지 문서들에 분야 표기 이름을 붙인다 — {@code DocumentRepositoryImpl}은 이 값을
     * {@code null}로 비워 둔다(6번 작업 리뷰 1차로 옮겨 왔다, {@code DocumentListItem.withDomainLabel}
     * Javadoc 참고). 영속성 계층 클래스가 서비스 계층 인터페이스인 {@link DomainCatalog}를
     * 직접 올려다보면 의존 방향이 거꾸로 되는데, 실제로 그 역방향이 스프링 빈 순환 참조로
     * 이어졌다 — {@code DomainSettingService}(그 {@code DomainCatalog} 구현체)가 분야 삭제
     * 사용량 확인용으로 {@code DocumentRepository}를 물면서다. 조회 뒤에 이 서비스가
     * {@code page.map(...)}로 붙이는 것은 {@link #withEditions}와 같은 자리, 같은 방식이다 —
     * 편 이름도 "리포지토리가 모르는 값을 조회 뒤에 서비스가 붙인다"는 같은 이유로 여기서 붙인다.
     *
     * <p><b>모든 항목에 붙인다.</b> {@link #withEditions}가 짝이 있는 문서만 골라 붙이는 것과
     * 달리, 분야 이름은 선택적 배지가 아니라 <b>모든 문서가 항상 가져야 하는 값</b>이다 —
     * 조건 없이 페이지 전체를 매핑한다.
     */
    private Page<DocumentListItem> withDomainLabels(Page<DocumentListItem> page) {
        return page.map(item -> item.withDomainLabel(domainCatalog.displayName(item.domain())));
    }

    /**
     * 이 페이지 문서들에 편(입문/심화) 이름을 붙인다 — <b>짝이 실제로 있는 것만</b>(2026-09-03).
     *
     * <p><b>왜 페이지 안에서만 짝을 찾지 않나.</b> 두 편은 같은 날 만들어지므로 목록에서 대개
     * 나란히 오지만, 페이지 경계에 걸리거나 태그·분야 필터가 한쪽만 걸러 내면 짝이 다른
     * 페이지에 있다. 그러면 <b>같은 문서가 페이지를 넘길 때마다 배지가 붙었다 떨어졌다 한다</b>.
     * 목록 안에서 찾는 것이 공짜라는 이유로 그 흔들림을 받아들일 이유가 없다.
     *
     * <p><b>쿼리는 한 방 늘어난다.</b> 후보 slug를 모아 {@code findExistingSlugs}로 한 번에 묻는다 —
     * 문서마다 존재 확인을 하면 20건짜리 페이지에 쿼리가 20번 나간다(그 메서드가 원래
     * 그 N+1을 막으려고 생겼다). 빈 목록으로 부르면 {@code IN ()}이 되어 문법 오류가 나므로
     * 위에서 먼저 막는다.
     */
    private Page<DocumentListItem> withEditions(Page<DocumentListItem> page) {
        // 짝은 같은 주제의 다른 편 아무것이나다 — 개념편·입문편만 있는 주제도 편 이름을 단다
        List<String> candidates = page.getContent().stream()
                .flatMap(item -> DocumentEditions.otherEditionsOf(item.slug()).stream())
                .distinct()
                .toList();
        if (candidates.isEmpty()) {
            return page;
        }
        Set<String> existing = new HashSet<>(documentRepository.findExistingSlugs(candidates));
        Set<String> trimmed = new HashSet<>(documentRepository.findSlugsOfTrimmedTopics(
                page.getContent().stream().map(DocumentListItem::slug).toList()));
        return page.map(item -> trimmed.contains(item.slug())
                || DocumentEditions.otherEditionsOf(item.slug()).stream().anyMatch(existing::contains)
                ? item.withEdition(DocumentEditions.labelOf(item.slug()))
                : item);
    }

    /** slug로 문서 단건. 없으면 {@link ErrorCode#DOC_001}(404).
     * 단건은 본문·태그가 전부 필요해서 엔티티 조회 그대로 둔다(open-in-view=false라
     * LAZY 태그 접근은 이 트랜잭션 안에서 끝낸다).
     *
     * <p>{@code @Cacheable}(로드맵 2): 같은 slug 재요청은 DB 대신 Redis에서 응답 DTO를 꺼낸다.
     * 캐싱 대상 선정 이유·TTL·직렬화는 DocumentCacheConfig 주석 참고. 무효화는 관리자
     * 수정/삭제(AdminDocumentService)가 담당한다. <b>엔티티가 아니라 DTO를 캐싱</b>하는 이유:
     * 엔티티는 LAZY 프록시·영속성 컨텍스트와 얽혀 직렬화가 위험하고, 캐시에서 꺼낸 뒤의
     * 변경 감지 오동작 여지도 있다 — 응답 완성본(DTO)이 캐시에 안전한 형태다. */
    @Cacheable(cacheNames = DocumentCacheConfig.DOCUMENT_CACHE, key = "#slug")
    @Transactional(readOnly = true)
    public DocumentDetailResponse getDocument(String slug) {
        Document document = documentRepository.findBySlug(slug)
                .filter(d -> !d.isHidden()) // 내려 둔 문서(V30)는 없는 문서와 똑같이 404
                .orElseThrow(() -> new BusinessException(ErrorCode.DOC_001));
        // 세 편의 존재를 한 번에 묻는다. 짝 링크와 편 목록이 같은 답을 보므로 둘이 어긋나지 않는다
        List<String> topic = DocumentEditions.topicSlugsOf(slug);
        Set<String> existing = new HashSet<>(topic.isEmpty() ? List.of()
                : documentRepository.findExistingSlugs(topic.stream().filter(s -> !s.equals(slug)).toList()));
        String counterpart = DocumentEditions.counterpartSlugOf(slug);
        List<DocumentDetailResponse.EditionLink> editions = topic.stream()
                .filter(s -> s.equals(slug) || existing.contains(s))
                .map(s -> new DocumentDetailResponse.EditionLink(s, DocumentEditions.labelOf(s)))
                .toList();
        boolean trimmed = !documentRepository.findSlugsOfTrimmedTopics(List.of(slug)).isEmpty();
        return DocumentDetailResponse.withEditions(document, domainCatalog.displayName(document.getDomain()),
                existing.contains(counterpart) ? counterpart : null, editions.size() > 1 ? editions : List.of(), trimmed);
    }

}
