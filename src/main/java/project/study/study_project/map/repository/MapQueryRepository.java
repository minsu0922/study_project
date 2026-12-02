package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import project.study.study_project.document.domain.Document;
import project.study.study_project.global.common.DomainCode;

import java.util.Collection;
import java.util.List;

/** 지도에 쓰는 읽기 쿼리 — 개념 주제와, 그 주제에 이어진 공개 문서. */
public interface MapQueryRepository extends Repository<Document, Long> {

    @Query("select t.id as id, t.domain as domain, t.topic as topic, t.shortName as shortName from TopicQueueItem t "
            + "where t.kind = project.study.study_project.llm.domain.TopicKind.CONCEPT and t.domain in :domains "
            + "order by t.sortOrder asc, t.id asc")
    List<TopicRow> conceptTopics(@Param("domains") Collection<DomainCode> domains);

    /** 심화편인가. 본문을 읽어 오지 않고 DB에서 가린다 — 기준은 ClaudeDocumentGenerator.editionOf와 같아야 한다 */
    String ADVANCED = "case when locate(:mark, d.contentMd) > 0 or locate(:legacyMark, d.contentMd) > 0 "
            + "then true else false end as advanced ";

    @Query("select d.topicId as topicId, d.id as id, d.slug as slug, d.title as title, " + ADVANCED
            + "from Document d where d.hidden = false and d.topicId in :topicIds order by d.id asc")
    List<DocRow> linkedDocuments(@Param("topicIds") Collection<Long> topicIds,
                                 @Param("mark") String mark, @Param("legacyMark") String legacyMark);

    /** 코드 역마다 문제 수(problem.topic_id, V58) */
    @Query("select p.topicId as topicId, count(p) as cnt from project.study.study_project.quiz.domain.Problem p "
            + "where p.hidden = false and p.topicId in :ids group by p.topicId")
    List<TopicCount> countProblemsByTopic(@Param("ids") Collection<Long> ids);

    /** 코드 역마다 내 진도. 같은 문제를 여러 번 풀어도 한 번으로 센다 */
    @Query("""
            select p.topicId as topicId,
                   count(distinct p.id) as attempted,
                   count(distinct case when s.correct = true then p.id end) as solved
            from project.study.study_project.quiz.domain.Submission s join s.problem p
            where s.userId = :userId and p.hidden = false and p.topicId in :ids
            group by p.topicId
            """)
    List<TopicProgress> progressByTopic(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);

    /** 주제마다 검수를 기다리는 문서 초안 수 — 관리 콘솔 「역 공사」 */
    @Query("select d.topicId as topicId, count(d) as cnt from project.study.study_project.llm.domain.GeneratedDocumentDraft d "
            + "where d.status = project.study.study_project.llm.domain.DraftStatus.PENDING and d.topicId is not null group by d.topicId")
    List<TopicCount> pendingDocumentDrafts();

    /** 코드 주제마다 검수를 기다리는 문제 초안 수 */
    @Query("select d.topicId as topicId, count(d) as cnt from project.study.study_project.llm.domain.GeneratedProblemDraft d "
            + "where d.status = project.study.study_project.llm.domain.DraftStatus.PENDING and d.topicId is not null group by d.topicId")
    List<TopicCount> pendingProblemDrafts();

    interface TopicCount {
        Long getTopicId();

        long getCnt();
    }

    interface TopicProgress {
        Long getTopicId();

        long getAttempted();

        long getSolved();
    }

    @Query("select s.domain as domain, s.lineColor as lineColor from DomainSetting s")
    List<ColorRow> lineColors();

    interface ColorRow {
        DomainCode getDomain();

        int getLineColor();
    }

    /** 주제 없이 나온 공개 문서 — 관리자가 직접 쓰거나 올린 글, 주제가 지워진 글 */
    @Query("select d.id as id, d.domain as domain, d.slug as slug, d.title as title, " + ADVANCED
            + "from Document d where d.hidden = false and d.topicId is null and d.domain in :domains order by d.id asc")
    List<LooseDocRow> looseDocuments(@Param("domains") Collection<DomainCode> domains,
                                     @Param("mark") String mark, @Param("legacyMark") String legacyMark);

    interface LooseDocRow extends DocText {
        DomainCode getDomain();
    }

    interface TopicRow {
        Long getId();

        DomainCode getDomain();

        String getTopic();

        String getShortName();
    }

    interface DocRow extends DocText {
        Long getTopicId();
    }

    /** 주제와 이어졌든 아니든 역에 붙는 문서 한 편 */
    interface DocText {
        Long getId();

        String getSlug();

        String getTitle();

        boolean getAdvanced();
    }
}
