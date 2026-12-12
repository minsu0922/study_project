package project.study.study_project.inquiry.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import project.study.study_project.inquiry.domain.Inquiry;

public record InquiryAnswerRequest(
        @NotBlank(message = "답을 적어 주세요.")
        @Size(max = Inquiry.TEXT_MAX, message = "답은 1,000자까지 쓸 수 있어요.")
        String answer
) {
}
