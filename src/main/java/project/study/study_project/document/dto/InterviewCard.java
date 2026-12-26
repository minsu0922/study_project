package project.study.study_project.document.dto;

/**
 * 면접 질문 카드 한 장(docs/learning/36). 답은 처음부터 함께 내려간다.
 * 스스로 채점하는 카드라 숨길 정답이 없다. 문서 화면에서도 누구나 읽는 글이다.
 *
 * @param slug          질문이 나온 문서 — 화면이 「출처」 링크를 단다
 * @param domain        분야 코드 값. 표기 이름은 화면이 api.js DOMAINS로 단다
 */
public record InterviewCard(String slug, String documentTitle, String domain, String question, String answerMd) {
}
