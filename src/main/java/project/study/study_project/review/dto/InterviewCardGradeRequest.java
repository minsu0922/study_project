package project.study.study_project.review.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 카드 한 장의 스스로 채점. slug·question은 카드 응답에 받은 값 그대로다 */
public record InterviewCardGradeRequest(
        @NotBlank @Size(max = 150) String slug,
        @NotBlank @Size(max = 500) String question,
        @NotNull Boolean knew) {
}
