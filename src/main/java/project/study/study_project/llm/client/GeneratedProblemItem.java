package project.study.study_project.llm.client;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import project.study.study_project.document.support.FigureRequests;
import project.study.study_project.global.common.ProblemType;

import java.util.List;

/**
 * Claude 구조화 출력(Structured Output)용 응답 스키마 — 문서 13.
 *
 * <p>이 record가 곧 "붕어빵 틀"이다: SDK가 record 정의에서 JSON 스키마를 자동 생성해
 * API에 보내고, 모델은 <b>이 스키마에 맞는 JSON만</b> 반환하도록 강제된다.
 * 그래서 "응답 형식이 매번 달라 파싱이 깨지는" 문제가 원천적으로 없다.
 *
 * <p>스키마 제약상 모든 필드가 필수(required)라 "값 없음"을 null 대신 빈 값으로 받는다:
 * 객관식의 answer는 빈 문자열 {@code ""}, OX/단답형의 choices는 빈 배열 {@code []},
 * 근거 문서 없이 만든 날의 sourceQuote는 빈 문자열 {@code ""}.
 * (구조화 출력은 nullable 필드 표현이 제한적이라, 프롬프트 규칙 + 서비스에서 정규화하는
 * 쪽이 스키마를 비트는 것보다 단순하다.) null 변환은 LlmProblemService가 담당.
 *
 * <p>{@code @JsonPropertyDescription}은 사람용 주석이 아니라 <b>모델에게 전달되는 필드 설명</b>이다
 * — 스키마에 description으로 포함되어 모델이 각 필드를 올바르게 채우도록 유도한다.
 */
@JsonClassDescription("CS 학습 퀴즈 문제 목록")
public record GeneratedProblemItem(

        // 2026-11-27 초급 유형 섞기. 다른 칸과 달리 맨 앞이다 — 유형이 answer·choices의 모양을 정하므로
        // 모델이 먼저 적어야 한다. "형태를 먼저 정하면 재료를 지어낸다"(questionKind 주석)는 걱정은
        // 여기 해당하지 않는다. 유형과 재료 절은 코드가 문서 형식을 보고 미리 정해 준다(TypeMix).
        // 옛 파일·단일 유형 실행에서는 null이고, 그때는 파일의 유형을 쓴다(typeOr).
        @JsonPropertyDescription("이 문제의 유형. 요청의 '유형 구성'에 적힌 것 중 하나. "
                + "유형 구성이 없으면 요청의 '유형'과 같은 값")
        ProblemType type,

        @JsonPropertyDescription("문제 지문. 한국어. 여러 줄짜리 로그·표·명령 출력은 지문에 넣지 말고 exhibit에 적는다")
        String question,

        // 지문 바로 뒤에 둔다. 지문이 물음을 세우고, 자료는 그 물음이 가리키는 값이나 그림을 댄다.
        // 저장할 때 초안의 code 칸에 언어 EXHIBIT_LANGUAGE로 들어가 화면이 고정폭·줄 번호로 그린다.
        @JsonPropertyDescription("지문에 딸린 자료. 로그 몇 줄, 실행 계획, 설정 일부, HTTP 헤더, 명령 출력, "
                + "시각별 지표 표처럼 학습자가 읽고 판단할 평문이다. 고급·중급은 코드가 답을 가를 때 자바 코드 몇 줄도 쓴다. 첫 줄을 sequenceDiagram이나 "
                + "flowchart TD로 쓰면 mermaid 그림으로, xychart-beta로 쓰면 차트로 그린다. 문제에 맞게 새로 만든다. "
                + "고급은 20줄 이내, 초급·중급은 5줄(그림은 화살표 5개) 이내에 한 번에 1개 문제까지. "
                + "한 줄 80자 이내, 마크다운 금지. 자료가 없으면 빈 문자열")
        String exhibit,

        @JsonPropertyDescription("채점 기준값. 객관식·짝짓기면 빈 문자열, OX면 O 또는 X, "
                + "단답형이면 정답(복수 정답은 |로 구분), 순서 배열이면 정답 순서를 choices의 번호로 "
                + "이어 적는다(예: 4|2|1|3)")
        String answer,

        @JsonPropertyDescription("해설. <왜 정답인지>의 근거만 쓴다. 오답이 왜 틀렸는지는 "
                + "각 보기의 rationale에 적으므로 여기서 되풀이하지 않는다")
        String explanation,

        @JsonPropertyDescription("보기 목록. 객관식이면 정확히 4개(정답 1개), 짝짓기면 4쌍"
                + "(text=왼쪽, matchText=오른쪽), 순서 배열이면 배열할 항목 4개(correct는 전부 false). "
                + "OX·단답형이면 빈 배열")
        List<GeneratedChoice> choices,

        @JsonPropertyDescription("이 문제의 근거가 된 문서 원문 한 줄. 문서에서 그대로 복사해 옮긴다"
                + "(요약·수정 금지). 근거 문서 없이 만든 문제면 빈 문자열")
        String sourceQuote,

        @JsonPropertyDescription("문제 목록에 뜰 한 줄 제목. 무엇에 관한 문제인지를 명사구로 적는다"
                + "(예: TIME_WAIT가 쌓여 포트가 마르는 이유). 상황 서술이 아니고, 의문형 어미나 "
                + "물음표로 끝내지 않으며, 줄표(—)로 부연을 달지 않는다. 40자 이내")
        String title,

        @JsonPropertyDescription("이 문제가 묻는 형태. SITUATION=실무 장면을 주고 원인·판단을 묻는다"
                + "(고급 전용 — 중급에는 쓰지 않는다), "
                + "COMPARISON=두 방식을 나란히 놓고 무엇이 가르는지 묻는다, "
                + "CAUSE=왜 그렇게 하는가를 직접 묻는다, "
                + "JUDGMENT=진술 넷 중 옳거나 틀린 것을 고른다(중급 전용), "
                + "SEQUENCE=단계가 있는 동작의 순서를 묻는다(중급 전용)")
        QuestionKind questionKind,

        // 2026-09-19 신설. 고급이 네 주기 연속 3개 중 1~2개만 나왔는데, 버려진 자리는 전부
        // <지문이 빈 껍데기>였고 이유가 어디에도 없었다. 재료가 마른 것인지, 형태 제한에 막힌
        // 것인지, 중복 회피에 걸린 것인지 가를 수 없으니 고칠 곳도 정할 수 없었다.
        //
        // 맨 뒤에 둔 이유는 위 필드들과 같다 — 순서가 곧 생성 순서라, 지문을 쓰려다 멈춘 <뒤에>
        // 왜 멈췄는지를 적게 한다. 앞에 두면 "못 만든다"를 먼저 정해 버리는 길이 열린다.
        // 별도 봉투(Batch) 필드가 아니라 항목 필드로 둔 이유: 빈 자리 하나하나의 이유가 다를 수
        // 있고, 봉투를 바꾸면 ProblemGenerator의 반환 타입과 호출부 전부가 바뀐다.
        @JsonPropertyDescription("문제를 만들었으면 빈 문자열. 요청 개수를 채우지 못해 이 자리의 question을 "
                + "비워 둘 때만 채운다: 왜 못 만들었는지 한 문장 — 어느 절의 재료가 모자랐는지, "
                + "허용된 형태로는 만들 수 없었는지, 이미 낸 문제와 겹쳐서인지를 구체적으로 적는다")
        String skipReason
) {
    /** 자료를 문제의 code 칸에 담을 때 쓰는 언어 값. java가 아니어야 자바 코스 통계에 섞이지 않는다. */
    public static final String EXHIBIT_LANGUAGE = "text";

    /** 그림 자료(mermaid 흐름도·시퀀스·차트)의 언어 값. 화면이 이 자료만 그림으로 그린다. */
    public static final String EXHIBIT_DIAGRAM_LANGUAGE = "mermaid";

    /** 손그림 자료({@code ![설명](/images/problems/x.svg)} 한 줄)의 언어 값. 관리 화면 저장과 같은 값이다. */
    public static final String EXHIBIT_IMAGE_LANGUAGE = "image";

    /**
     * 그림으로 그리는 첫 줄. 흐름도와 시퀀스만 연다. api.js의 isDiagramSource와 같은 규칙이다 —
     * 한쪽만 바꾸면 서버는 그림이라 하고 화면은 글자로 보인다.
     */
    public static final java.util.regex.Pattern DIAGRAM_HEADER = java.util.regex.Pattern.compile(
            "^(?:(?:flowchart|graph)\\s+(?:TD|TB|BT|LR|RL)\\b|sequenceDiagram\\b|xychart-beta\\b).*");

    /** 저장할 언어 값. 자료가 없으면 null. */
    public String exhibitLanguage() {
        if (!hasExhibit()) {
            return null;
        }
        if (FigureRequests.problemImagePathOf(normalizedExhibit()) != null) {
            return EXHIBIT_IMAGE_LANGUAGE;
        }
        String first = normalizedExhibit().lines().findFirst().orElse("").strip();
        return DIAGRAM_HEADER.matcher(first).matches() ? EXHIBIT_DIAGRAM_LANGUAGE : EXHIBIT_LANGUAGE;
    }

    public boolean hasDiagramExhibit() {
        return EXHIBIT_DIAGRAM_LANGUAGE.equals(exhibitLanguage());
    }

    /** 유형 없이 만드는 편의 생성자 — 유형 칸(2026-11-27)을 붙이기 전의 전체 생성자다. */
    public GeneratedProblemItem(String question, String exhibit, String answer, String explanation,
                                List<GeneratedChoice> choices, String sourceQuote, String title,
                                QuestionKind questionKind, String skipReason) {
        this(null, question, exhibit, answer, explanation, choices, sourceQuote, title, questionKind, skipReason);
    }

    /** 이 문제의 유형. 적혀 있지 않으면(옛 파일·단일 유형 실행) {@code fallback} — 보통 파일의 유형이다. */
    public ProblemType typeOr(ProblemType fallback) {
        return type != null ? type : fallback;
    }

    public GeneratedProblemItem withType(ProblemType newType) {
        return new GeneratedProblemItem(newType, question, exhibit, answer, explanation, choices, sourceQuote,
                title, questionKind, skipReason);
    }

    /** 지문만 바꾼 사본. 검수 편집이 쓴다 — 생성자를 직접 부르면 유형을 빠뜨리기 쉽다. */
    public GeneratedProblemItem withQuestion(String newQuestion) {
        return new GeneratedProblemItem(type, newQuestion, exhibit, answer, explanation, choices, sourceQuote,
                title, questionKind, skipReason);
    }

    /** 해설과 보기만 바꾼 사본. 검수가 고친 해설·오답 설명을 넣을 때 쓴다. */
    public GeneratedProblemItem withExplanationAndChoices(String newExplanation, List<GeneratedChoice> newChoices) {
        return new GeneratedProblemItem(type, question, exhibit, answer, newExplanation, newChoices, sourceQuote,
                title, questionKind, skipReason);
    }

    /** 자료 없이 만드는 편의 생성자 — 자료 칸을 붙이기 전의 전체 생성자다. */
    public GeneratedProblemItem(String question, String answer, String explanation,
                                List<GeneratedChoice> choices, String sourceQuote, String title,
                                QuestionKind questionKind, String skipReason) {
        this(question, "", answer, explanation, choices, sourceQuote, title, questionKind, skipReason);
    }

    public boolean hasExhibit() {
        return exhibit != null && !exhibit.isBlank();
    }

    /**
     * 저장할 자료. 앞뒤 빈 줄과 모든 줄에 공통인 들여쓰기만 뺀다.
     * strip()을 쓰면 첫 줄 들여쓰기만 사라져 표의 열이 어긋난다. 자료가 없으면 null.
     */
    public String normalizedExhibit() {
        if (!hasExhibit()) {
            return null;
        }
        return exhibit.replaceFirst("^(?:[ \\t]*+\\r?\\n)++", "").stripTrailing().stripIndent();
    }

    /**
     * 검수 AI처럼 문제를 처음 보는 쪽에 넘길 지문. 자료가 있으면 지문 아래에 붙인다.
     * 손그림 자료는 경로 한 줄만으로는 내용을 알 수 없어, 그림 속 글자를 대신 싣는다(2026-11-15).
     */
    public String questionWithExhibit() {
        if (!hasExhibit()) {
            return question;
        }
        String figure = FigureRequests.problemImageTextOf(normalizedExhibit());
        return figure != null
                ? question + "\n[자료 — 손그림. 그림은 볼 수 없어 설명과 그림 속 글자를 위에서부터 옮겼다]\n" + figure
                : question + "\n[자료]\n" + normalizedExhibit();
    }

    /**
     * 사유 없이 만드는 편의 생성자 — 2026-09-19에 {@code skipReason}을 붙이기 전의 전체 생성자다.
     * 문제를 <b>만든</b> 쪽(테스트, DB 초안을 되살리는 {@code LlmProblemService})은 사유가 늘 빈 값이라
     * 이 생성자를 그대로 쓰게 둔다 — 위의 짧은 생성자들과 같은 처방이다.
     */
    public GeneratedProblemItem(String question, String answer, String explanation,
                                List<GeneratedChoice> choices, String sourceQuote, String title,
                                QuestionKind questionKind) {
        this(question, answer, explanation, choices, sourceQuote, title, questionKind, "");
    }

    /**
     * 인용 없이 만드는 편의 생성자 — 인용을 도입하기 전 코드와 테스트가 그대로 컴파일되게 한다.
     *
     * <p>{@link SourceDocument}가 {@code Kind}를 덧붙일 때 쓴 것과 같은 처방이다. 새 필드를
     * 뒤에 붙이고 짧은 생성자를 남기면, 이 필드와 상관없는 곳(OX·단답형 테스트, 규약 검증
     * 테스트)이 전부 손대지 않아도 된다 — 손대야 할 곳이 많을수록 정작 봐야 할 변경이 묻힌다.
     */
    public GeneratedProblemItem(String question, String answer, String explanation,
                                List<GeneratedChoice> choices) {
        this(question, answer, explanation, choices, "");
    }

    /**
     * 제목 없이 만드는 편의 생성자 — 위와 같은 이유로 남긴다(2026-08-21에 {@code title} 추가).
     *
     * <p><b>{@code title}을 맨 뒤에 붙인 것은 호환 때문만이 아니다.</b> record 필드 순서가 곧
     * 구조화 출력 스키마의 속성 순서이고, 모델은 그 순서대로 값을 쓴다. 지문·보기·해설을
     * 다 쓴 뒤에 제목을 붙이면 <b>자기가 방금 만든 문제를 보고</b> 이름을 짓는다.
     * 앞에 두면 제목을 먼저 정하고 거기에 맞춰 문제를 쓰게 되는데, 그건 순서가 거꾸로다.
     */
    public GeneratedProblemItem(String question, String answer, String explanation,
                                List<GeneratedChoice> choices, String sourceQuote) {
        this(question, answer, explanation, choices, sourceQuote, "");
    }

    /**
     * 유형 없이 만드는 편의 생성자 — 위 둘과 같은 이유로 남긴다(2026-08-25에 {@code questionKind} 추가).
     *
     * <p><b>{@code title}보다도 뒤에 붙인 이유</b>는 앞의 두 필드와 같다 — record 필드 순서가 곧
     * 구조화 출력 스키마의 속성 순서이고 모델은 그 순서대로 쓴다. 유형을 맨 앞에 두면
     * <b>형태를 먼저 정하고 거기 맞춰 문제를 쓰게</b> 되는데, 그러면 "이 재료로 무엇을 물을까"가
     * 아니라 "비교형을 써야 하니 비교할 것을 찾자"가 된다. 문서에 없는 대조를 지어내는 지름길이다.
     * 지문·보기·해설을 다 쓴 뒤에 <b>자기가 방금 만든 문제를 보고</b> 형태를 적게 한다.
     *
     * <p>{@code null}이 되는 경우: 이 생성자를 쓴 테스트, 그리고 유형을 도입하기 <b>전에</b>
     * 만들어져 이미 저장된 초안. 검사 쪽은 {@code null}을 "선언 안 함"으로 보고 조용히 넘어간다 —
     * 옛 초안이 갑자기 경고를 달고 나오면 검수자가 경고를 안 보게 된다.
     */
    public GeneratedProblemItem(String question, String answer, String explanation,
                                List<GeneratedChoice> choices, String sourceQuote, String title) {
        this(question, answer, explanation, choices, sourceQuote, title, null);
    }

    /**
     * 객관식 보기 한 개.
     *
     * <p><b>{@code rationale}이 맨 뒤인 것은 이 record에서도 순서가 곧 생성 순서이기 때문이다.</b>
     * 모델은 보기 문장을 쓰고 → 정답인지 정한 뒤 → 왜 틀렸는지를 적는다. 설명을 앞에 두면
     * "이런 오해를 담아야지"를 먼저 정하고 거기 맞춰 보기를 쓰게 되는데, 그러면 지문의
     * 조건과 무관한 오해가 들어온다. 바깥 record가 {@code title}·{@code questionKind}를
     * 맨 뒤에 붙인 것과 같은 판단이다.
     */
    public record GeneratedChoice(
            @JsonPropertyDescription("보기 내용")
            String text,

            @JsonPropertyDescription("이 보기가 정답이면 true. 문제당 정확히 1개만 true")
            boolean correct,

            @JsonPropertyDescription("이 보기가 <오답일 때만> 왜 틀렸는지 한 줄로 적는다"
                    + "(어떤 오해에서 비롯되는지를 밝힌다). 정답 보기면 빈 문자열 — "
                    + "정답의 근거는 explanation이 맡는다. 보기를 번호로 가리키지 마라")
            String rationale,

            @JsonPropertyDescription("짝짓기 문제에서만 채운다. 이 항목(text)과 이어질 오른쪽 설명. "
                    + "그 개념에서만 참인 문장이어야 하고, 왼쪽 용어를 그대로 쓰면 안 된다. "
                    + "짝짓기가 아니면 빈 문자열")
            String matchText
    ) {
        /**
         * 설명 없이 만드는 편의 생성자 — 이 필드가 생기기 전 테스트가 그대로 컴파일되게 한다.
         * 바깥 record의 짧은 생성자들과 같은 이유다.
         */
        public GeneratedChoice(String text, boolean correct) {
            this(text, correct, "", "");
        }

        /** 짝 없이(객관식·순서 배열) 만드는 편의 생성자 — 같은 이유로 남긴다(2026-08-31). */
        public GeneratedChoice(String text, boolean correct, String rationale) {
            this(text, correct, rationale, "");
        }

        /**
         * 짝짓기 한 쌍 — 정답 보기 개념이 없으므로 {@code correct}는 {@code false}로 고정한다.
         * 모델이 객관식 습관대로 {@code true}를 하나 찍어 보내도 저장 단계에서 무시되지만,
         * 우리 코드가 만드는 쪽은 애초에 그 값을 만들지 않게 한다.
         */
        public static GeneratedChoice pair(String text, String matchText) {
            return new GeneratedChoice(text, false, "", matchText);
        }
    }

    /** 구조화 출력의 최상위 스키마 — 문제 배열을 감싸는 봉투(최상위는 객체여야 해서 필요). */
    public record Batch(
            @JsonPropertyDescription("생성된 문제 목록")
            List<GeneratedProblemItem> problems
    ) {
    }
}
