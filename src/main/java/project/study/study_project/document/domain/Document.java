package project.study.study_project.document.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.tag.domain.Tag;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * CS 지식 문서 — DB의 {@code document} 테이블과 대응(문서 01-data-model).
 *
 * <p>설계 메모:
 * <ul>
 *   <li><b>태그 연결은 {@code @ManyToMany} + {@code document_tag} 조인 테이블</b>로 매핑한다.
 *       MVP는 문서를 API로 만들지 않고 시드(SQL)로 넣으며 <b>읽기 전용</b>이라, 별도 연결 엔티티
 *       (DocumentTag) 없이 다대다 매핑만으로 충분하다. (태그 편집 기능이 생기면 그때 연결 엔티티로 승격)
 *   <li>연관은 <b>지연(LAZY) 로딩</b>. 목록 조회 시 문서마다 태그를 따로 읽는 N+1이 생기지만,
 *       {@code default_batch_fetch_size=100}으로 완화하고 본격 최적화는 로드맵1(QueryDSL+fetch join)로 미룬다.
 *   <li>본문 {@code content_md}는 MySQL {@code LONGTEXT}. Hibernate에 이를 알려 주려고
 *       {@code @JdbcTypeCode(LONGVARCHAR)}를 붙였다(그냥 String이면 VARCHAR로 취급될 수 있음).
 *   <li>{@code updated_at}은 {@code @LastModifiedDate}로 수정 시 자동 갱신(auditing).
 * </ul>
 */
@Entity
@Table(name = "document")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private DomainCode domain;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, unique = true, length = 150)
    private String slug;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR) // MySQL LONGTEXT에 대응
    @Column(name = "content_md", nullable = false)
    private String contentMd;

    @Column(length = 500)
    private String source;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "document_tag",
            joinColumns = @JoinColumn(name = "document_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    private Set<Tag> tags = new LinkedHashSet<>();

    /** 비공개 여부(V30). 내려 둔 문서는 목록·단건·문제의 근거 링크에서 빠진다. */
    @Column(nullable = false)
    private boolean hidden;

    /** 이 글이 다루는 주제(V51). 주제가 지워지면 DB가 null로 돌린다. 수정 폼이 모르는 칸이라 update()는 건드리지 않는다. */
    @Column(name = "topic_id")
    private Long topicId;

    /** 사람이 연결을 푼 문서(V52). 주제가 지워져 비게 된 것과 다르다. 백필은 이 문서를 다시 잇지 않는다. */
    @Column(name = "topic_unlinked", nullable = false)
    private boolean topicUnlinked;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    private Document(DomainCode domain, String title, String slug, String contentMd,
                     String source, Set<Tag> tags) {
        this.domain = domain;
        this.title = title;
        this.slug = slug;
        this.contentMd = contentMd;
        this.source = source;
        this.tags = new LinkedHashSet<>(tags);
    }

    public void linkTopic(Long topicId) {
        this.topicId = topicId;
        this.topicUnlinked = false;
    }

    /** 사람이 연결을 푼다. 푼 사실을 남겨야 백필이 되돌리지 않는다. */
    public void unlinkTopic() {
        this.topicId = null;
        this.topicUnlinked = true;
    }

    /** 관리자 등록용 팩터리. slug 중복 검사는 서비스 책임(DOC_002). */
    public static Document create(DomainCode domain, String title, String slug, String contentMd,
                                  String source, Set<Tag> tags) {
        return new Document(domain, title, slug, contentMd, source, tags);
    }

    /**
     * 관리자 수정용 — 폼 전체 제출 방식이라 내용 필드를 통째로 교체한다.
     * 태그도 컬렉션을 갈아끼우면 JPA가 조인 테이블(document_tag)의 diff를 알아서 반영한다.
     * {@code updated_at}은 @LastModifiedDate가 자동 갱신.
     */
    public void update(DomainCode domain, String title, String slug, String contentMd,
                       String source, Set<Tag> tags) {
        this.domain = domain;
        this.title = title;
        this.slug = slug;
        this.contentMd = contentMd;
        this.source = source;
        this.tags.clear();
        this.tags.addAll(tags);
    }

    public void hide() {
        this.hidden = true;
    }

    public void show() {
        this.hidden = false;
    }
}
