package project.study.study_project.document.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.document.domain.Document;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.domainsetting.dto.DomainTitle;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Document 저장소.
 *
 * <p>목록 검색(필터·페이징)은 처음엔 Specification으로 구현했다가 <b>로드맵 1에서
 * QueryDSL 구현({@link DocumentRepositoryCustom})으로 교체</b>했다. 이유(실측은 docs/08):
 * Specification+엔티티 조회는 태그 N+1(설정으로 완화해도 잠복)과 본문(LONGTEXT) 불필요 전송이
 * 있었고, QueryDSL DTO 프로젝션은 쿼리 2방 고정 + 필요한 컬럼만 읽는다.
 */
public interface DocumentRepository extends JpaRepository<Document, Long>, DocumentRepositoryCustom {

    /** slug로 문서 단건 조회(없으면 DOC_001). */
    Optional<Document> findBySlug(String slug);

    /** 관리자 문서 등록/수정 시 slug 중복 검사(DOC_002)용. */
    boolean existsBySlug(String slug);

    /**
     * slug 하나의 제목만 — 검수 화면의 <b>짝 편 제목 대조</b>용(2026-09-04, {@code LlmDocumentService}).
     *
     * <p>{@link #findBySlug}로도 되지만 그건 엔티티를 통째로 읽는다. 본문이 LONGTEXT라
     * 12,000자짜리 문서를 <b>제목 한 줄 보려고</b> 끌어오는 셈이 된다. 이 조회는 검수 목록의
     * 카드마다 한 번씩 도므로 그 낭비가 페이지 크기만큼 곱해진다.
     */
    @Query("select d.title from Document d where d.slug = :slug")
    Optional<String> findTitleBySlug(@Param("slug") String slug);

    /**
     * 모든 문서 제목 — 클라우드 문서 생성 배치의 <b>중복 주제 회피 목록</b>으로 내보낸다(docs/15).
     *
     * <p>제목만 뽑는 이유: 본문(LONGTEXT)까지 딸려오면 수십~수백 KB를 읽어 버리는데, 필요한 건
     * "이미 다룬 주제가 무엇인가"뿐이다. 정렬을 id로 두어 결과 순서를 고정한다 —
     * 순서가 흔들리면 내용이 같은데도 스냅샷 파일이 매번 바뀐 것으로 보인다
     * ({@code ExistingDocumentsExporter}가 변경 여부로 파일 쓰기를 결정한다).
     */
    /** 관리 목록의 태그 필터에 채울 이름 — 문서에 실제로 붙은 것만. 붙은 곳 없는 태그를 고르면 늘 0건이다 */
    @Query("select distinct t.name from Document d join d.tags t order by t.name")
    List<String> findUsedTagNames();

    @Query("select d.title from Document d order by d.id")
    List<String> findAllTitles();

    /** 공개 문서의 분야별 수 — 문서 목록의 옆 기둥. */
    @Query("select d.domain as domain, count(d) as cnt from Document d where d.hidden = false group by d.domain")
    List<DomainCountRow> countPublicByDomain();

    /** 공개 문서의 태그별 수. 많이 달린 태그부터 — 옆 기둥이 앞쪽 몇 개만 보여 준다. */
    @Query("""
            select t.name as name, count(d) as cnt from Document d join d.tags t
            where d.hidden = false group by t.name order by count(d) desc, t.name
            """)
    List<TagCountRow> countPublicByTag();

    interface DomainCountRow {
        DomainCode getDomain();

        long getCnt();
    }

    interface TagCountRow {
        String getName();

        long getCnt();
    }

    /**
     * 분야를 함께 뽑는다 — 회피 목록을 <b>[분야] 제목</b> 꼴로 내보내려고(2026-09-03).
     *
     * <p>{@link #findAllTitles()}를 두고 하나 더 만든 이유: 제목만 쓰는 자리가 아직 있고,
     * 쓰지도 않을 분야를 매번 함께 읽을 이유가 없다. 정렬을 id로 고정하는 이유는 위와 같다 —
     * 순서가 흔들리면 내용이 같은데도 스냅샷 파일이 매번 바뀐 것으로 보인다.
     */
    @Query("select new project.study.study_project.domainsetting.dto.DomainTitle(d.domain, d.title) "
            + "from Document d order by d.id")
    List<DomainTitle> findAllDomainTitles();

    /**
     * 주어진 slug 중 <b>실제로 존재하는 것</b>만 골라 낸다 — 문제 화면의 "개념 문서 읽기" 링크용(3단계).
     *
     * <p><b>왜 존재 확인이 필요한가.</b> 문제의 {@code document_slug}는 FK가 아니라 이름표일 뿐이라
     * 가리키는 문서가 없을 수 있다(V9). 특히 흔한 경우가 <b>문제는 승인했는데 문서는 아직
     * 검수 대기</b>인 상황이다 — 검수 순서를 강제하지 않으므로 정상적으로 자주 생긴다.
     * 확인 없이 링크를 걸면 학습자가 눌렀을 때 "문서를 찾을 수 없습니다"를 만난다.
     *
     * <p><b>왜 {@code existsBySlug}를 반복하지 않고 목록으로 받나.</b> 오답노트는 한 화면에 20건이
     * 나오는데 건마다 조회하면 쿼리가 20번 나간다(N+1). slug를 모아 한 번에 묻고 결과를
     * {@code Set}으로 만들어 걸러 내면 <b>항상 쿼리 한 방</b>이다.
     *
     * <p>빈 목록으로 호출하면 {@code IN ()}이 되어 DB에 따라 문법 오류가 난다 — 호출부가
     * 비었을 때 아예 부르지 않도록 막아야 한다(그래서 이 메서드에는 방어를 두지 않았다).
     */
    @Query("select d.slug from Document d where d.slug in :slugs and d.hidden = false")
    List<String> findExistingSlugs(@Param("slugs") Collection<String> slugs);

    /** 주어진 slug 중 대기열에서 개념편이나 심화편을 끈 주제의 문서. 짝이 없어도 편 이름을 단다(SR #425) */
    @Query("select d.slug from Document d, TopicQueueItem t where d.topicId = t.id and d.slug in :slugs"
            + " and (t.skipConcept = true or t.skipAdvanced = true)")
    List<String> findSlugsOfTrimmedTopics(@Param("slugs") Collection<String> slugs);

    /** 편을 끈 주제의 문서 slug 전부 — 코스·다음 글처럼 문서 전체를 한 번에 보는 자리용 */
    @Query("select d.slug from Document d, TopicQueueItem t where d.topicId = t.id"
            + " and (t.skipConcept = true or t.skipAdvanced = true)")
    List<String> findAllSlugsOfTrimmedTopics();

    /**
     * 분야 삭제 전 사용량 확인(6번 작업, {@code DomainSettingService#delete})용 —
     * 이 분야를 쓰는 문서가 몇 건인지. {@link ProblemRepository#countByDomain}과 같은 이유.
     */
    long countByDomain(DomainCode domain);

    /**
     * 주제 연결만 바꾼다. 엔티티로 고치면 {@code @LastModifiedDate}가 수정일을 새로 찍어,
     * 본문을 안 고친 글이 홈과 목록에서 방금 고친 글로 보인다.
     *
     * @param unlinked 사람이 푼 것인가. 백필은 이 값이 참인 문서를 다시 잇지 않는다
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Document d set d.topicId = :topicId, d.topicUnlinked = :unlinked where d.id = :id")
    void updateTopicLink(@Param("id") Long id, @Param("topicId") Long topicId, @Param("unlinked") boolean unlinked);

    /** 면접 질문 카드의 재료 — 「### Q.」 절이 있는 공개 문서. 본문을 잘라야 해서 엔티티째 읽는다(docs/learning/36) */
    @Query("select d from Document d where d.hidden = false and d.contentMd like '%### Q.%' order by d.id")
    List<Document> findPublicWithInterviewQuestions();

    /** 복습할 카드들의 문서를 한 번에 — 카드마다 부르면 쿼리가 카드 수만큼 나간다 */
    List<Document> findBySlugInAndHiddenFalse(Collection<String> slugs);

    /** 랜딩 화면의 문서 수 — 내려 둔 문서는 읽을 수 없으므로 세지 않는다. */
    long countByHiddenFalse();
}
