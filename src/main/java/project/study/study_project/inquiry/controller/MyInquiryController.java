package project.study.study_project.inquiry.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.inquiry.dto.InquiryItem;
import project.study.study_project.inquiry.dto.InquiryRequest;
import project.study.study_project.inquiry.service.InquiryService;

/** 문의 보내기와 내가 보낸 문의. */
@RestController
@RequestMapping("/api/me/inquiries")
@RequiredArgsConstructor
public class MyInquiryController {

    private final InquiryService inquiryService;

    @GetMapping
    public ApiResponse<PageResponse<InquiryItem>> mine(@AuthenticationPrincipal Long userId,
                                                       @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(inquiryService.mine(userId, pageable));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<InquiryItem> send(@AuthenticationPrincipal Long userId,
                                         @Valid @RequestBody InquiryRequest request) {
        return ApiResponse.ok(inquiryService.send(userId, request));
    }
}
