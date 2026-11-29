package project.study.study_project.admin.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import project.study.study_project.map.domain.TopicLink;

/** 두 주제를 손으로 환승으로 잇는 요청. */
public record AdminTopicLinkRequest(
        @NotNull(message = "첫 주제를 골라 주세요.") Long topicId,
        @NotNull(message = "둘째 주제를 골라 주세요.") Long otherId,
        @Size(max = TopicLink.MAX_REASON, message = "이유는 200자를 넘을 수 없습니다.") String reason
) {
}
