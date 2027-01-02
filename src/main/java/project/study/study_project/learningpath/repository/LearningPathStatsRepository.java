package project.study.study_project.learningpath.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.quiz.domain.Problem;

import java.util.Collection;
import java.util.List;

/**
 * 코스를 만들고 진도를 세는 데 쓰는 읽기 쿼리 모음. 문서·문제·제출을 함께 보므로
 * 어느 한 엔티티의 저장소에 두지 않았다. 숨긴 문제·문서는 전부 뺀다(V30).
 */
public interface LearningPathStatsRepository extends Repository<Problem, Long> {

    /**
     * 분야별 코스의 재료 — 공개 문서 전부와 사람이 정한 순번(V44, 없으면 null), 노선도의 역 순서(없으면 null).
     * 먼저 만든 문서가 앞이다(역이 없는 문서끼리의 순서 기준)
     */
    @Query("select d.id as id, d.domain as domain, d.slug as slug, d.title as title, o.seq as seq, t.sortOrder as stationOrder "
            + "from Document d left join DomainCourseOrder o on o.documentId = d.id "
            + "left join TopicQueueItem t on t.id = d.topicId "
            + "where d.hidden = false order by d.id asc")
    List<DocumentRow> findPublicDocuments();

    /** 관리 콘솔의 문서 고르기 — 내린 문서도 보인다(고른 뒤 내린 문서를 단계 목록에서 알아봐야 한다) */
    @Query("select d.id as id, d.domain as domain, d.slug as slug, d.title as title, d.hidden as hidden, o.seq as seq, "
            + "t.sortOrder as stationOrder "
            + "from Document d left join DomainCourseOrder o on o.documentId = d.id "
            + "left join TopicQueueItem t on t.id = d.topicId "
            + "order by d.domain asc, d.id asc")
    List<AdminDocumentRow> findAllDocumentsForAdmin();

    /** 분야별 노선 색 — 코스 목록의 줄이 노선도와 같은 색을 쓴다 */
    @Query("select s.domain as domain, s.lineColor as lineColor from DomainSetting s")
    List<DomainColor> findLineColors();

    interface DomainColor {
        DomainCode getDomain();

        int getLineColor();
    }

    interface AdminDocumentRow extends DocumentRow {
        boolean isHidden();
    }

    /** 공개 문서마다 붙은 태그 — 다음에 읽을 글을 태그로 채울 때 겹치는 정도를 잰다 */
    @Query("select d.slug as slug, t.name as name from Document d join d.tags t where d.hidden = false")
    List<SlugTag> findPublicSlugTags();

    /** 고른 문서의 본문 — 카드에 붙일 「핵심 요약」 첫 줄을 뽑는다. 두세 편만 부른다 */
    @Query("select d.slug as slug, d.contentMd as contentMd from Document d where d.slug in :slugs")
    List<SlugContent> findContents(@Param("slugs") Collection<String> slugs);

    interface SlugTag {
        String getSlug();

        String getName();
    }

    interface SlugContent {
        String getSlug();

        String getContentMd();
    }

    /** 단계마다 문제 수 — 문서로 묶인 문제 */
    @Query("select p.documentSlug as key, count(p) as cnt from Problem p "
            + "where p.hidden = false and p.documentSlug in :slugs group by p.documentSlug")
    List<KeyCount> countProblemsBySlug(@Param("slugs") Collection<String> slugs);

    /**
     * 코드 코스의 단계마다 문제 수 — 코드 주제로 묶는다. 주제가 없는 문제는 topicId가 null인 한 줄이다.
     * 코드 코스 쿼리는 모두 문서에서 낸 코드 문제(documentSlug 있음)를 뺀다. 그 문제는 분야 코스의 단계다
     */
    @Query("select p.topicId as topicId, count(p) as cnt from Problem p "
            + "where p.hidden = false and p.code is not null and p.codeLanguage = :lang and p.documentSlug is null group by p.topicId")
    List<TopicCount> countCodeProblemsByTopic(@Param("lang") String lang);

    interface TopicCount {
        Long getTopicId();

        long getCnt();
    }

    interface TopicProgress {
        Long getTopicId();

        long getAttempted();

        long getSolved();
    }

    /**
     * 내 진도 — 단계마다 제출한 문제 수와 맞힌 적 있는 문제 수.
     * 같은 문제를 여러 번 풀어도 한 번으로 센다(distinct). 맞힌 수는 "맞힌 적 있는 문제"다.
     */
    @Query("""
            select p.documentSlug as key,
                   count(distinct p.id) as attempted,
                   count(distinct case when s.correct = true then p.id end) as solved
            from Submission s join s.problem p
            where s.userId = :userId and p.hidden = false and p.documentSlug in :slugs
            group by p.documentSlug
            """)
    List<KeyProgress> progressBySlug(@Param("userId") Long userId, @Param("slugs") Collection<String> slugs);

    @Query("""
            select p.topicId as topicId,
                   count(distinct p.id) as attempted,
                   count(distinct case when s.correct = true then p.id end) as solved
            from Submission s join s.problem p
            where s.userId = :userId and p.hidden = false and p.code is not null and p.codeLanguage = :lang
                  and p.documentSlug is null
            group by p.topicId
            """)
    List<TopicProgress> codeProgressByTopic(@Param("userId") Long userId, @Param("lang") String lang);

    /** 문서 단계의 문제 — 난이도 정렬은 부르는 쪽이 한다(난이도가 문자열로 저장돼 DB 정렬은 알파벳순이다) */
    @Query("select p from Problem p where p.hidden = false and p.documentSlug = :slug order by p.id asc")
    List<Problem> findStepProblemsBySlug(@Param("slug") String slug);

    @Query("select p from Problem p where p.hidden = false and p.code is not null "
            + "and p.codeLanguage = :lang and p.topicId = :topicId order by p.id asc")
    List<Problem> findStepCodeProblems(@Param("lang") String lang, @Param("topicId") Long topicId);

    @Query("select p from Problem p where p.hidden = false and p.code is not null "
            + "and p.codeLanguage = :lang and p.topicId is null and p.documentSlug is null order by p.id asc")
    List<Problem> findStepCodeProblemsWithoutTopic(@Param("lang") String lang);

    /** 넘긴 문제 가운데 내가 맞힌 적 있는 것 — 단계 세트에서 아직 못 맞힌 문제를 앞에 세운다 */
    @Query("select distinct s.problem.id from Submission s "
            + "where s.userId = :userId and s.correct = true and s.problem.id in :ids")
    List<Long> findSolvedProblemIds(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);

    interface DocumentRow {
        Long getId();

        DomainCode getDomain();

        String getSlug();

        String getTitle();

        /** 분야별 코스에서 사람이 정한 자리(V44). 정하지 않았으면 null */
        Integer getSeq();

        /** 노선도에서 이 문서 역의 순서(topic_queue.sort_order). 역에 붙지 않은 문서면 null */
        Integer getStationOrder();
    }

    interface KeyCount {
        String getKey();

        long getCnt();
    }

    interface DifficultyCount {
        Difficulty getDifficulty();

        long getCnt();
    }

    interface KeyProgress {
        String getKey();

        long getAttempted();

        long getSolved();
    }

    interface DifficultyProgress {
        Difficulty getDifficulty();

        long getAttempted();

        long getSolved();
    }
}
