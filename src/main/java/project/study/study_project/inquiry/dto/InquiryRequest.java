package project.study.study_project.inquiry.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import project.study.study_project.inquiry.domain.Inquiry;
import project.study.study_project.inquiry.domain.InquiryCategory;

public record InquiryRequest(
        @NotNull(message = "종류를 골라 주세요.")
        InquiryCategory category,
        @NotBlank(message = "내용을 적어 주세요.")
        @Size(max = Inquiry.TEXT_MAX, message = "내용은 1,000자까지 쓸 수 있어요.")
        String body
) {
}
