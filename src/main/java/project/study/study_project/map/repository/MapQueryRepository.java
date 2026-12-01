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
