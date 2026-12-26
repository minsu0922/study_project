package project.study.study_project.document.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.document.service.InterviewCardService;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.DomainCount;
import project.study.study_project.global.response.ApiResponse;

import java.util.List;

/**
 * 면접 질문 카드 뽑기 API(docs/learning/36). 문서처럼 비로그인에게도 연다(SecurityConfig).
 * 채점 기록과 복습은 review 모듈의 InterviewCardReviewController에 있다.
 */
@RestController
@RequiredArgsConstructor
public class InterviewCardController {

    private final InterviewCardService interviewCardService;

    /** 예: {@code GET /api/interview-cards?domain=NETWORK&size=10} */
    @GetMapping("/api/interview-cards")
    public ApiResponse<List<InterviewCard>> draw(@RequestParam(required = false) DomainCode domain,
                                                 @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(interviewCardService.draw(domain, size));
    }

    /** 카드가 있는 분야와 장수. 예: {@code GET /api/interview-cards/domains} */
    @GetMapping("/api/interview-cards/domains")
    public ApiResponse<List<DomainCount>> domains() {
        return ApiResponse.ok(interviewCardService.domains());
    }
}
