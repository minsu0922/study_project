package project.study.study_project.notice.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.notice.dto.NoticeDetail;
import project.study.study_project.notice.dto.NoticeRequest;
import project.study.study_project.notice.dto.NoticeSummary;
import project.study.study_project.notice.service.NoticeService;

/** 공지 관리. /api/admin/** 아래라 SecurityConfig가 관리자만 들인다. */
@RestController
@RequestMapping("/api/admin/notices")
@RequiredArgsConstructor
public class AdminNoticeController {

    private final NoticeService noticeService;

    @GetMapping
    public ApiResponse<PageResponse<NoticeSummary>> list(@RequestParam(required = false) String q,
                                                         @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(noticeService.searchAll(q, page));
    }

    @GetMapping("/{id}")
    public ApiResponse<NoticeDetail> get(@PathVariable Long id) {
        return ApiResponse.ok(noticeService.get(id));
    }

    @PostMapping
    public ApiResponse<NoticeDetail> create(@Valid @RequestBody NoticeRequest req) {
        return ApiResponse.ok(noticeService.create(req));
    }

    @PutMapping("/{id}")
    public ApiResponse<NoticeDetail> update(@PathVariable Long id, @Valid @RequestBody NoticeRequest req) {
        return ApiResponse.ok(noticeService.update(id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        noticeService.delete(id);
        return ApiResponse.ok();
    }
}
