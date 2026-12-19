package project.study.study_project.quiz.dto;

import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.ProblemType;

import java.time.LocalDateTime;

/**
 * 오답노트 항목 — API 스펙(docs/03 GET /api/me/wrong-answers).
 *
 * <p>오답노트는 "복습"이 목적이라 정답·해설을 <b>바로</b> 보여준다(채점을 이미 치른 문제이므로).
 *
 * <p>{@code myAnswer}/{@code correctAnswer}는 저장 원문이 아니라 <b>표시용 문자열</b>이다 —
 * 객관식 저장값은 choiceId(예 "2")인데 그대로 보여주면 무의미해서, 서비스가
 * AnswerDisplay 규칙으로 보기 text("물리 계층")로 바꿔서 넣는다. 변환에 도메인 규칙이
 * 필요해서 DTO 자체 from() 대신 서비스에서 조립한다.
 *
 * @param lastSubmittedAt 이 문제를 마지막으로 틀린 시각(재도전 이력 중 최신 오답 기준)
 * @param documentSlug    이 문제의 근거가 된 개념 문서 slug(docs/15 3단계).
 *                        <b>실제로 존재하는 문서일 때만</b> 채워진다 — 아직 검수 대기인 문서를
 *                        가리키면 {@code null}이라 화면이 죽은 링크를 걸지 않는다.
 *                        틀린 문제야말로 개념 문서로 돌아갈 이유가 가장 큰 자리다
 * @param myAnswerRationale <b>내가 고른 그 보기</b>가 왜 틀렸는지 한 줄(V15). 없으면 {@code null}.
 *                        <p>보기 넷의 설명을 다 싣지 않는 이유는 이 화면이 보기를 그리지 않기
 *                        때문이다 — 복습 카드에서 알고 싶은 것은 "내가 왜 틀렸나" 하나다
 *                        ({@code AnswerDisplay.userAnswerRationaleOf})
 */
public record WrongAnswerItem(
        Long problemId,
        DomainCode domain,
        Difficulty difficulty,
        ProblemType type,
        String question,
        String myAnswer,
        String correctAnswer,
        String explanation,
        LocalDateTime lastSubmittedAt,
        String documentSlug,
        String myAnswerRationale,
        /** 지문과 함께 보여 줄 코드(V39). 코드 문제가 아니면 {@code null}. */
        String code,
        Integer codeFocusLine,
        /** 코드인지 글 자료(text)인지. 화면이 이 값으로 터미널 창과 코드 상자를 가른다. */
        String codeLanguage,
        /** 접힌 줄에 보여 줄 제목. 옛 문제는 {@code null}이라 화면이 지문으로 대신한다. */
        String title
) {
}
