package project.study.study_project.llm.dto;

import jakarta.validation.constraints.Size;

/**
 * 노선도 역 이름을 바꾸는 요청(V54). 비워 보내면 이름을 지운다.
 *
 * <p>분야·주제를 고치는 PATCH와 따로 둔 이유는 {@link AdminTopicBoxesRequest}와 같다.
 */
public record AdminTopicShortNameRequest(
        @Size(max = 20, message = "역 이름은 20자를 넘을 수 없습니다.")
        String shortName
) {
}
