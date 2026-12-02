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
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.client.CodeProblem;
import project.study.study_project.llm.client.QuestionKind;

import java.time.LocalDateTime;

/**
 * LLM이 생성한 문제 초안 — {@code generated_problem_draft} 테이블(V6)과 대응.
 *
 * <p>설계 메모(docs/13, ADR-0006):
 * <ul>
 *   <li><b>Problem과 별도 테이블인 이유</b>: problem 테이블에 status 컬럼을 얹는 대안도 있었지만,
 *       그러면 퀴즈·복습·오늘의 퀴즈의 <b>모든 조회에 "승인된 것만" 필터가 번져야</b> 하고
 *       하나라도 빠뜨리면 미검수 문제가 사용자에게 노출된다. 초안을 딴 방에 두면
 *       기존 조회는 한 줄도 안 바꿔도 안전하다 — 실수할 수 있는 구조 자체를 없애는 선택.
 *   <li><b>보기는 JSON 문자열</b>({@code choicesJson}): 초안은 채점에 쓰이지 않는 임시 데이터라
 *       choice처럼 정규화하지 않는다(V6 주석 참고). 파싱은 서비스 계층(ObjectMapper)이 담당.
 *   <li><b>상태 전이를 엔티티 메서드로 강제</b>: approve()/reject()만이 상태를 바꿀 수 있고,
 *       이미 처리된 초안에 다시 호출하면 예외(LLM_002) — "승인 버튼 두 번 클릭" 같은
 *       중복 처리를 서비스가 아니라 도메인 규칙으로 막는다.
 * </ul>
 */
@Entity
@Table(name = "generated_problem_draft")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GeneratedProblemDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private DomainCode domain;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private Difficulty difficulty;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProblemType type;

    /**
     * 목록에 뜰 한 줄 제목 — 없으면 {@code null}(V13). 승인 시 {@link project.study.study_project.quiz.domain.Problem}으로
     * 그대로 옮겨진다.
     *
     * <p><b>초안 단계부터 들고 있는 이유</b>는 {@link #documentSlug}와 같다 — 검수자가 검수함
     * 목록을 훑을 때 필요하고, 승인 시점에 만들어 내려면 그때 모델을 다시 불러야 한다.
     * 게다가 제목은 <b>지문을 쓴 모델이 그 자리에서 붙이는 것</b>이 가장 정확하다.
     */
    @Column(length = 120)
    private String title;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String question;

    @Column(length = 500)
    private String answer;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column
    private String explanation;

    /** 객관식 보기 [{"text":..,"correct":..}] JSON. 객관식이 아니면 NULL. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "choices_json")
    private String choicesJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DraftStatus status;

    /** 생성에 사용한 모델명 — 모델 교체 시 품질 비교(승인율)를 낼 수 있게 기록. */
    @Column(nullable = false, length = 50)
    private String model;

    /**
     * 근거 인용 대조의 결과 — 문제가 없으면 {@code null}(V18, 2026-09-02).
     *
     * <p><b>이 저장소에서 유일하게 "저장해 두는 검사 결과"다.</b> 나머지 품질 경고는 조회할 때마다
     * 다시 잰다({@code LlmProblemService.toResponse}) — 규칙을 고치면 대기 중인 초안도 새 잣대를
     * 받아야 하기 때문이다. 그런데 이 검사만은 재계산에 필요한 입력이 <b>검수 시점에 사라지고
     * 없다</b>: 모델이 돌려준 {@code sourceQuote}는 초안에 저장하지 않고(학습자에게 보일 값이
     * 아니다), 근거 문서 본문은 업로드 경로에서 요청과 함께 사라진다.
     *
     * <p>그래서 문서와 인용을 <b>둘 다 손에 쥐고 있는 유일한 순간</b>인 생성 시점에 한 번 재서
     * 그 결과만 남긴다. 검수 화면은 이 값을 나머지 경고와 같은 자리에 섞어 보여 준다 —
     * 검수자에게는 "언제 잰 경고인가"가 아니라 "무엇이 걸렸나"만 중요하다.
     */
    @Column(name = "source_quote_check", length = 500)
    private String sourceQuoteCheck;

    /**
     * AI 문제 검수 지적 JSON — {@code DraftAiFinding} 목록(V29).
     * {@code null}은 검수를 안 돌린 초안이고, 빈 목록({@code []})은 돌렸는데 지적이 없는 것이다.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "ai_findings_json")
    private String aiFindingsJson;

    /** 지문과 함께 보여 줄 코드(V39). 코드 문제가 아니면 {@code null}. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column
    private String code;

    @Column(name = "code_language", length = 20)
    private String codeLanguage;

    /** 코드 문제의 유형(V41). */
    @Enumerated(EnumType.STRING)
    @Column(name = "code_kind", length = 15)
    private CodeProblem.Kind codeKind;

    /** 배치가 실제로 돌려 확인한 출력(V41). 검수자가 정답 보기와 한 번 더 견준다. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "expected_output")
    private String expectedOutput;

    /** 화면이 강조할 줄(V42). 빈칸이 있는 줄이나 바꿀 줄. 없으면 {@code null}. */
    @Column(name = "code_focus_line")
    private Integer codeFocusLine;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    /** 거절 유형(V47). 유형을 받기 전에 거절한 초안은 {@code null}(미분류) */
    @Enumerated(EnumType.STRING)
    @Column(name = "reject_type", length = 30)
    private RejectType rejectType;

    /**
     * 근거가 된 개념 문서의 slug — 없으면 {@code null}(V9, 2단계).
     *
     * <p>4일 주기의 2·3·4일차에 만들어진 문제는 그 주기 1일차 문서의 slug를 갖는다.
     * 승인 시 {@code Problem.documentSlug}로 그대로 옮겨진다.
     *
     * <p><b>초안 단계부터 들고 있는 이유</b>: 검수자가 "이 문제가 어느 문서에서 나왔는지"를
     * 보고 판단해야 한다. 승인 시점에 붙이려면 그때 다시 계산해야 하는데, 생성 시점의
     * 근거를 나중에 복원하는 것은 불가능하다(그날의 주기 계산을 되짚어야 한다).
     */
    @Column(name = "document_slug", length = 150)
    private String documentSlug;

    /**
     * 이 문제가 <b>묻는 형태</b> — 없으면 {@code null}(V14, 2026-08-25).
     *
     * <p>중급에 형태를 다섯으로 열면서({@link QuestionKind}) 함께 들어왔다. 검사가 조회 시점에
     * 도는데(문서 초안과 같은 방식), 그때 "이 문제가 상황형이라 선언했는가"를 알아야
     * 지문 길이 하한을 걸지 말지가 정해진다.
     *
     * <p><b>{@code null}인 경우</b>: 이 컬럼이 생기기 전에 만들어진 초안, 그리고 모델이
     * 선언하지 않은 경우. 검사 쪽은 둘 다 "선언 안 함"으로 보고 조용히 넘어간다 —
     * 옛 초안이 갑자기 경고를 달고 나오면 검수자가 경고 전체를 안 보게 된다.
     *
     * <p>승인해도 {@code Problem}으로 넘어가지 않는다. 이 값은 출제 품질을 재는 데만 쓰이고
     * 학습자에게 보일 일이 없다 — {@link #documentSlug}가 넘어가는 것과는 이유가 다르다.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "question_kind", length = 15)
    private QuestionKind questionKind;

    /** 승인으로 생성된 problem.id (FK 아님 — 이력 성격, V6 주석 참고). */
    @Column(name = "approved_problem_id")
    private Long approvedProblemId;

    /** 코드 문제가 나온 코드 주제(V58). 승인하면 문제로 옮긴다. 파일의 주제가 대기열에 없으면 null */
    @Column(name = "topic_id")
    private Long topicId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    private GeneratedProblemDraft(DomainCode domain, Difficulty difficulty, ProblemType type, String title,
                                  String question, String answer, String explanation,
                                  String choicesJson, String model, String documentSlug,
                                  QuestionKind questionKind, String sourceQuoteCheck) {
        this.domain = domain;
        this.difficulty = difficulty;
        this.type = type;
        this.title = title;
        this.question = question;
        this.answer = answer;
        this.explanation = explanation;
        this.choicesJson = choicesJson;
        this.status = DraftStatus.PENDING;
        this.model = model;
        this.documentSlug = documentSlug;
        this.questionKind = questionKind;
        this.sourceQuoteCheck = sourceQuoteCheck;
    }

    /**
     * 생성 직후 저장용 팩터리 — 초안은 항상 PENDING으로 태어난다.
     *
     * <p>{@code title}과 {@code question}이 나란한 String 두 개라 순서를 바꿔도 컴파일된다.
     * 컬럼 순서(V13)·필드 순서와 같게 맞춰 두었으니 부르는 쪽도 그 순서로 적는다.
     */
    public static GeneratedProblemDraft pending(DomainCode domain, Difficulty difficulty, ProblemType type,
                                                String title, String question, String answer,
                                                String explanation, String choicesJson,
                                                String model, String documentSlug,
                                                QuestionKind questionKind, String sourceQuoteCheck) {
        return new GeneratedProblemDraft(domain, difficulty, type, title,
                question, answer, explanation, choicesJson, model, documentSlug, questionKind,
                sourceQuoteCheck);
    }

    /**
     * AI 검수 지적을 붙인다. 팩터리 인자로 받지 않는 이유: 지적은 배치 파일로 들어온 초안에만
     * 있고, 화면에서 만든 초안은 검수를 돌리지 않는다.
     */
    /** 코드 문제의 코드와 대조 값을 붙인다. 코드 문제 파일로 들어온 초안에만 있다(V39, V41). */
    public void attachCode(CodeProblem.Part part) {
        this.code = part.code();
        this.codeLanguage = part.language();
        this.codeKind = part.kind();
        this.expectedOutput = part.expectedOutput();
        this.codeFocusLine = part.focusLine();
    }

    /**
     * 개념 문제의 자료(로그·표)를 코드 칸에 붙인다. codeKind는 비워 둔다 —
     * 실행 검증도, 코드 보기도 없는 문제라서다. 승인하면 code·codeLanguage가 문제로 그대로 옮겨 간다.
     */
    public void attachExhibit(String exhibit, String language) {
        this.code = exhibit;
        this.codeLanguage = language;
    }

    /** 코드 칸에 든 것이 자료면 돌려준다. 코드 문제의 코드는 자료가 아니다. */
    public String exhibitOrNull() {
        return codeKind == null && code != null && !CodeProblem.LANGUAGE_JAVA.equals(codeLanguage) ? code : null;
    }

    public void linkTopic(Long topicId) {
        this.topicId = topicId;
    }

    public void recordAiFindings(String aiFindingsJson) {
        this.aiFindingsJson = aiFindingsJson;
    }

    /**
     * AI 검수가 낸 고친 문장을 받아들인다. 대기 중인 초안만 고칠 수 있다 —
     * 승인된 초안은 이미 정식 문제를 만들었고, 그쪽은 문제 관리에서 고친다.
     *
     * @param explanation 해설을 고치지 않았으면 지금 값 그대로 넘긴다. 질문·보기도 같다
     */
    public void applyAiSuggestion(String question, String explanation, String choicesJson, String aiFindingsJson) {
        requirePending();
        this.question = question;
        this.explanation = explanation;
        this.choicesJson = choicesJson;
        this.aiFindingsJson = aiFindingsJson;
    }

    /** 승인 처리 — 생성된 problem.id를 이력으로 남긴다. 이미 처리된 초안이면 LLM_002. */
    public void approve(Long problemId) {
        requirePending();
        this.status = DraftStatus.APPROVED;
        this.approvedProblemId = problemId;
        this.reviewedAt = LocalDateTime.now();
    }

    /** 거절 처리 — 사유(선택)는 프롬프트 개선 참고용으로 남긴다. 유형 없는 거절은 통계 테스트용이다 */
    public void reject(String reason) {
        reject(null, reason);
    }

    /** @param type 거절 유형. 관리 화면은 반드시 넘긴다({@code LlmProblemService.reject}) */
    public void reject(RejectType type, String reason) {
        requirePending();
        this.status = DraftStatus.REJECTED;
        this.rejectType = type;
        this.rejectReason = reason;
        this.reviewedAt = LocalDateTime.now();
    }

    /**
     * 복구 — 거절한 초안을 검수 대기로 되돌린다.
     *
     * <p><b>왜 거절만 되돌릴 수 있나.</b> 거절된 초안은 <b>아무것도 만들지 않았다</b>.
     * 대기함에서 빠졌을 뿐이라 되돌려도 잃을 것이 없다. 반면 승인된 초안은 이미 정식
     * {@code problem}을 만들었으므로, PENDING으로 되돌리면 승인 버튼을 또 누를 수 있고
     * <b>똑같은 문제가 두 개</b> 생긴다(문서와 달리 문제에는 slug 같은 중복 방지 장치가 없다).
     * 승인을 취소하고 싶으면 문제 관리에서 그 문제를 지우는 것이 옳은 경로다 —
     * 그쪽은 제출 이력이 있으면 삭제를 막아 주기까지 한다(QUIZ_003).
     *
     * <p><b>거절 사유를 지우지 않는 이유.</b> 남겨 두면 복구한 초안을 다시 볼 때 "저번에
     * 왜 거절했는지"를 알 수 있다. 게다가 컬럼을 새로 만들지 않고도 복구 여부를 구분할 수 있다 —
     * {@code status=PENDING}인데 {@code rejectReason}이 있으면 <b>한 번 거절됐다가 복구된 초안</b>이다.
     *
     * <p>프롬프트 되먹임에서는 저절로 빠진다: 거절 사례 조회가 {@code status = 'REJECTED'}로
     * 거르므로, 상태만 되돌려 놓으면 다음 생성에 더는 실리지 않는다(손댈 코드가 없다).
     *
     * @throws BusinessException 거절 상태가 아닐 때(LLM_002)
     */
    public void restore() {
        if (this.status != DraftStatus.REJECTED) {
            throw new BusinessException(ErrorCode.LLM_002,
                    "거절된 초안만 검수 대기로 되돌릴 수 있습니다. 현재 상태: " + this.status);
        }
        this.status = DraftStatus.PENDING;
        this.reviewedAt = null; // 아직 처리되지 않은 상태로 되돌아간다(NULL = 미처리)
    }

    private void requirePending() {
        if (this.status != DraftStatus.PENDING) {
            throw new BusinessException(ErrorCode.LLM_002);
        }
    }
}
