package project.study.study_project.inquiry.dto;

import project.study.study_project.inquiry.domain.Inquiry;

import java.time.LocalDateTime;

/** 내가 보낸 문의 한 건. {@code answeredAt}이 null이면 아직 답이 없다. */
public record InquiryItem(
        Long id,
        String categoryLabel,
        String body,
        String answer,
        LocalDateTime createdAt,
        LocalDateTime answeredAt
) {
    public static InquiryItem from(Inquiry i) {
        return new InquiryItem(i.getId(), i.getCategory().getLabel(), i.getBody(), i.getAnswer(),
                i.getCreatedAt(), i.getAnsweredAt());
    }
}
