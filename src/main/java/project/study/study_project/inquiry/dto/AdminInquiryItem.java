package project.study.study_project.inquiry.dto;

import project.study.study_project.inquiry.domain.Inquiry;
import project.study.study_project.user.domain.User;

import java.time.LocalDateTime;

/** 관리 콘솔의 문의 한 건. 계정 문의를 확인하려면 누구인지 알아야 해서 아이디와 닉네임을 함께 준다. */
public record AdminInquiryItem(
        Long id,
        Long userId,
        String username,
        String nickname,
        String categoryLabel,
        String body,
        String answer,
        LocalDateTime createdAt,
        LocalDateTime answeredAt
) {
    public static AdminInquiryItem of(Inquiry i, User user) {
        return new AdminInquiryItem(i.getId(), i.getUserId(), user.getUsername(), user.getNickname(),
                i.getCategory().getLabel(), i.getBody(), i.getAnswer(), i.getCreatedAt(), i.getAnsweredAt());
    }
}
