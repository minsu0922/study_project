package project.study.study_project.llm.client;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * 문서 사실 검수가 내는 지적 한 건 — docs/22 §3.1.
 *
 * <p>quote는 원문에서 그대로 복사해야 한다. 원문에 없는 인용은 코드가 버린다
 * ({@link ClaudeDocumentFactChecker#keepQuotedInDocument}).
 */
@JsonClassDescription("개념 문서에서 찾은 오류 한 건")
public record FactCheckFinding(

        @JsonPropertyDescription("틀린 내용이 들어 있는 문장. 문서에서 글자 그대로 복사한다. "
                + "한 문장만 옮긴다. 표에서는 칸 하나, 코드에서는 한 줄만 옮긴다")
        String quote,

        @JsonPropertyDescription("FACT_ERROR=사실과 다른 주장, "
                + "INTERNAL_MISMATCH=같은 문서의 다른 곳과 수치·설명이 어긋남, "
                + "CODE_MISMATCH=코드가 실제로 하는 일과 그 코드를 설명한 글이 다름")
        Kind kind,

        @JsonPropertyDescription("왜 틀렸는지. INTERNAL_MISMATCH면 어긋나는 상대 문장도 함께 적는다")
        String reason,

        @JsonPropertyDescription("올바른 내용 한두 문장. 어긋난 두 곳(코드와 설명도 포함) 중 어느 쪽이 맞는지 모르면 두 곳을 맞춰야 한다고만 적는다")
        String correction,

        @JsonPropertyDescription("공식 문서로 확인했다면 그 페이지 URL. 검색 결과에서 실제로 본 주소만 적는다. 없으면 빈 문자열")
        String sourceUrl,

        @JsonPropertyDescription("HIGH=틀린 이유를 분명히 댈 수 있다, "
                + "LOW=이유는 댈 수 있지만 버전이나 읽는 방식에 따라 맞을 수도 있다")
        Confidence confidence
) {

    /** 근거 URL 없이 만드는 편의 생성자 — 웹 검색을 끈 검수와 테스트가 쓴다. */
    public FactCheckFinding(String quote, Kind kind, String reason, String correction, Confidence confidence) {
        this(quote, kind, reason, correction, "", confidence);
    }

    /** UNDEFINED_TERM은 더 만들지 않는다(2026-11-13). 그 전에 저장된 지적을 읽으려고 남겨 둔다. */
    public enum Kind { FACT_ERROR, INTERNAL_MISMATCH, CODE_MISMATCH, UNDEFINED_TERM }

    public enum Confidence { HIGH, LOW }

    /** 구조화 출력의 최상위 봉투 — 최상위는 객체여야 한다. */
    public record Result(
            @JsonPropertyDescription("찾은 오류 목록. 없으면 빈 목록")
            List<FactCheckFinding> findings
    ) {
    }
}
