package project.study.study_project.admin.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.inquiry.dto.AdminInquiryItem;
import project.study.study_project.inquiry.dto.InquiryAnswerRequest;
import project.study.study_project.inquiry.service.InquiryService;

/** 관리 콘솔의 문의함. 권한은 {@code /api/admin/**} 경로 규칙이 막는다. */
@RestController
@RequestMapping("/api/admin/inquiries")
@RequiredArgsConstructor
public class AdminInquiryController {

    private final InquiryService inquiryService;

    @GetMapping
    public ApiResponse<PageResponse<AdminInquiryItem>> list(
            @RequestParam(defaultValue = "false") boolean answered,
            @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(inquiryService.list(answered, pageable));
    }

    @PostMapping("/{id}/answer")
    public ApiResponse<AdminInquiryItem> answer(@PathVariable Long id,
                                                @Valid @RequestBody InquiryAnswerRequest request) {
        return ApiResponse.ok(inquiryService.answer(id, request.answer()));
    }
}
