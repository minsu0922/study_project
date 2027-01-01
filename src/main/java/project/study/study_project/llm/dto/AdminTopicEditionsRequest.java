package project.study.study_project.llm.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 한 주제에서 만들 편과 입문편 코드 예제 개수를 고르는 요청(V68·V69). 입문편은 늘 만들어 칸이 없다.
 *
 * @param concept      개념편을 만드는가. 켜도 개념편 「글의 주제」가 없으면 만들지 않는다
 * @param advanced     심화편을 만드는가. 끄면 고급 문제일도 건너뛴다
 * @param codeExamples 입문편 코드 예제 최대 개수. {@code null}이면 프롬프트 기본(넣지 않음, SR #413)
 * @param codeProblems 문서 다음 날 자바 코드 문제도 내는가(V70). {@code null}이면 지금 값을 둔다
 */
public record AdminTopicEditionsRequest(
        boolean concept,
        boolean advanced,
        @Min(value = 0, message = "코드 예제 개수는 0~5개로 정해요.")
        @Max(value = 5, message = "코드 예제 개수는 0~5개로 정해요.")
        Integer codeExamples,
        Boolean codeProblems
) {

    /** 코드 문제 칸이 없는 요청 — V70 전의 호출부와 테스트가 쓴다 */
    public AdminTopicEditionsRequest(boolean concept, boolean advanced, Integer codeExamples) {
        this(concept, advanced, codeExamples, null);
    }

    /** 코드 예제 칸이 없는 요청 — V69 전의 호출부와 테스트가 쓴다 */
    public AdminTopicEditionsRequest(boolean concept, boolean advanced) {
        this(concept, advanced, null);
    }
}
