package project.study.study_project.llm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.time.LocalDateTime;

/**
 * LLM이 생성한 개념 문서 초안 — {@code generated_document_draft} 테이블(V8)과 대응. docs/15.
 *
 * <p>{@link GeneratedProblemDraft}의 문서판이다. 구조를 일부러 똑같이 맞췄다 —
 * 상태 전이를 엔티티 메서드로만 허용하고, 이미 처리된 초안에 다시 호출하면 예외(LLM_002).
 * 두 초안이 다르게 동작하면 관리자 화면과 서비스 코드에서 매번 "문서는 어땠더라"를
 * 다시 확인해야 하는데, 그 확인 비용이 곧 버그가 된다.
 *
 * <p><b>상태를 필드로 두고 setter를 열지 않는 이유</b>: {@code draft.setStatus(APPROVED)}가
 * 가능하면 승인 처리와 문서 등록이 갈라질 수 있다 — 상태만 APPROVED인데 정식 문서는 없는
 * 유령 행이 생긴다. {@link #approve(Long)}는 document.id를 <b>반드시</b> 받게 해서
 * "승인했다면 그 결과물이 있다"를 타입으로 강제한다.
 *
 * <p><b>검증 결과를 컬럼으로 저장하지 않는 이유</b>: 제목 불일치·필수 절 누락 같은 판정은
 * 저장하지 않고 조회할 때마다 다시 계산한다({@code LlmDocumentService}). 검증 규칙은 실물을
 * 보며 계속 손볼 것이라, 저장해 두면 <b>이미 흡수된 초안은 옛 규칙으로 굳어</b> 규칙을
 * 고쳐도 화면이 안 바뀐다. 본문 몇 KB를 훑는 계산이라 비용도 무시할 만하다.
 */
@Entity
@Table(name = "generated_document_draft")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GeneratedDocumentDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private DomainCode domain;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 150)
    private String slug;

    /** 마크다운 본문. 3,000자를 넘나들어 TEXT로는 모자랄 수 있어 LONGTEXT(V8). */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "content_md", nullable = false)
    private String contentMd;

    /** 태그 {@code ["security","auth"]} JSON. 파싱은 서비스 계층(ObjectMapper)이 담당. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "tags_json")
    private String tagsJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DraftStatus status;

    /** 생성에 사용한 모델명 — 모델 교체 시 품질 비교(승인율)를 낼 수 있게 기록. */
    @Column(nullable = false, length = 50)
    private String model;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    /** 승인으로 생성된 document.id (FK 아님 — 이력 성격, V8 주석 참고). */
    @Column(name = "approved_document_id")
    private Long approvedDocumentId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    /** AI 사실 검수 지적 {@code FactCheckFinding} 목록 JSON(V45). 검수를 안 돌렸으면 {@code null}. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "fact_findings_json")
    private String factFindingsJson;

    /** 독자 점검 지적 {@code DraftReaderFinding} 목록 JSON(V49). 점검을 안 돌렸으면 {@code null}. 승인을 막지 않는다. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "reader_findings_json")
    private String readerFindingsJson;

    /** 그 편의 교정 교열 결과 {@code PolishResults.Edition} JSON(V50). 교정 교열을 안 돌렸으면 {@code null}. 승인을 막지 않는다. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "polish_result_json")
    private String polishResultJson;

    /** 글의 주제 id(V51). 외래키는 없다. 승인 전에 주제가 지워져도 초안 흡수가 깨지지 않게 한다. */
    @Column(name = "topic_id")
    private Long topicId;

    private GeneratedDocumentDraft(DomainCode domain, String title, String slug,
                                   String contentMd, String tagsJson, String model) {
        this.domain = domain;
        this.title = title;
        this.slug = slug;
        this.contentMd = contentMd;
        this.tagsJson = tagsJson;
        this.status = DraftStatus.PENDING;
        this.model = model;
    }

    /** 흡수 직후 저장용 팩터리 — 초안은 항상 PENDING으로 태어난다. */
    public static GeneratedDocumentDraft pending(DomainCode domain, String title, String slug,
                                                 String contentMd, String tagsJson, String model) {
        return new GeneratedDocumentDraft(domain, title, slug, contentMd, tagsJson, model);
    }

    /** 흡수할 때 배치 파일의 사실 검수 지적 중 이 편 것을 담는다. 처리 상태와 상관없이 기록이다. */
    public void recordFactFindings(String factFindingsJson) {
        this.factFindingsJson = factFindingsJson;
    }

    /** 흡수할 때 배치 파일의 그 편 독자 점검 지적을 담는다. */
    public void recordReaderFindings(String readerFindingsJson) {
        this.readerFindingsJson = readerFindingsJson;
    }

    /** 흡수할 때 배치 파일의 주제 id를 담는다. 승인하면 문서로 옮긴다. */
    public void recordTopic(Long topicId) {
        this.topicId = topicId;
    }

    /** 흡수할 때 배치 파일의 그 편 교정 교열 결과를 담는다. */
    public void recordPolishResult(String polishResultJson) {
        this.polishResultJson = polishResultJson;
    }

    /**
     * 독자 점검 지적을 처리한다(수락이면 본문도 바뀐다). 대기 중인 초안만 고칠 수 있다.
     *
     * @param contentMd 본문을 고치지 않았으면 지금 값 그대로 넘긴다
     */
    public void resolveReaderFinding(String contentMd, String readerFindingsJson) {
        requirePending();
        this.contentMd = contentMd;
        this.readerFindingsJson = readerFindingsJson;
    }

    /** 승인 처리 — 생성된 document.id를 이력으로 남긴다. 이미 처리된 초안이면 LLM_002. */
    public void approve(Long documentId) {
        requirePending();
        this.status = DraftStatus.APPROVED;
        this.approvedDocumentId = documentId;
        this.reviewedAt = LocalDateTime.now();
    }

    /** 거절 처리 — 사유(선택)는 프롬프트 개선 참고용으로 남긴다. */
    public void reject(String reason) {
        requirePending();
        this.status = DraftStatus.REJECTED;
        this.rejectReason = reason;
        this.reviewedAt = LocalDateTime.now();
    }

    /**
     * 복구 — 거절한 초안을 검수 대기로 되돌린다. 규칙과 근거는
     * {@link GeneratedProblemDraft#restore()}와 동일하다(거절만 가능, 사유는 남긴다).
     *
     * <p>문서에는 한 가지가 더 딸려 온다. 거절된 문서의 slug는 {@code _existing-documents.json}의
     * {@code rejectedSlugs}로 내보내져 배치가 <b>"이 문서로는 문제를 만들지 마라"</b>로 읽는다.
     * 그 목록도 {@code status = 'REJECTED'}로 조회하므로, 복구하면 저절로 빠진다 —
     * 즉 <b>복구한 문서로 다시 문제를 만들 수 있게 된다</b>. 손댈 코드는 없지만
     * 스냅샷 파일이 갱신되도록 앱을 한 번 켜고 커밋해야 반영된다.
     *
     * @throws BusinessException 거절 상태가 아닐 때(LLM_002)
     */
    public void restore() {
        if (this.status != DraftStatus.REJECTED) {
            throw new BusinessException(ErrorCode.LLM_002,
                    "거절된 초안만 검수 대기로 되돌릴 수 있어요. 현재 상태: " + this.status);
        }
        this.status = DraftStatus.PENDING;
        this.reviewedAt = null;
    }

    /**
     * 사실 검수 지적을 처리한다. 대기 중인 초안만 고칠 수 있다 —
     * 승인한 초안은 이미 정식 문서가 됐고, 그쪽은 문서 관리에서 고친다.
     *
     * @param contentMd 본문을 고치지 않았으면 지금 값 그대로 넘긴다
     */
    public void resolveFactFinding(String contentMd, String factFindingsJson) {
        requirePending();
        this.contentMd = contentMd;
        this.factFindingsJson = factFindingsJson;
    }

    private void requirePending() {
        if (this.status != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }
    }
}
