package project.study.study_project.llm.dto;

/**
 * 한 주제에서 만들 편을 고르는 요청(V68). 입문편은 늘 만들어 칸이 없다.
 *
 * @param concept  개념편을 만드는가. 켜도 개념편 「글의 주제」가 없으면 만들지 않는다
 * @param advanced 심화편을 만드는가. 끄면 고급 문제일도 건너뛴다
 */
public record AdminTopicEditionsRequest(boolean concept, boolean advanced) {
}
