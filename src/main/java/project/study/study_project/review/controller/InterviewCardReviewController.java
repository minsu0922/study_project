package project.study.study_project.review.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.review.dto.InterviewCardGradeRequest;
import project.study.study_project.review.service.InterviewCardReviewService;

import java.time.LocalDateTime;
import java.util.List;

/** 면접 질문 카드의 채점 기록과 복습(docs/learning/36 2단계). /api/me 아래라 로그인해야 한다. */
@RestController
@RequestMapping("/api/me/interview-cards")
@RequiredArgsConstructor
public class InterviewCardReviewController {

    private final InterviewCardReviewService interviewCardReviewService;

    /** 알았다·몰랐다 기록. 몰랐다면 복습 사다리 첫 칸에 오른다 */
    @PostMapping("/grade")
    public ApiResponse<Void> grade(@AuthenticationPrincipal Long userId,
                                   @Valid @RequestBody InterviewCardGradeRequest request) {
        interviewCardReviewService.grade(userId, request);
        return ApiResponse.ok();
    }

    /** 오늘 복습할 카드 */
    @GetMapping("/due")
    public ApiResponse<List<InterviewCard>> due(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(interviewCardReviewService.due(userId, LocalDateTime.now()));
    }
}
