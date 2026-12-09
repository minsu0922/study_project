package project.study.study_project.notice.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.notice.dto.NoticeDetail;
import project.study.study_project.notice.dto.NoticeSummary;
import project.study.study_project.notice.service.NoticeService;

import java.util.List;

/** 방문자용 공지. 로그인 없이 본다(SecurityConfig). */
@RestController
@RequestMapping("/api/notices")
@RequiredArgsConstructor
public class NoticeController {

    private final NoticeService noticeService;

    @GetMapping
    public ApiResponse<PageResponse<NoticeSummary>> list(@RequestParam(required = false) String q,
                                                         @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok(noticeService.search(q, page));
    }

    /** 커뮤니티 화면 위 최근 공지 띠. */
    @GetMapping("/recent")
    public ApiResponse<List<NoticeSummary>> recent() {
        return ApiResponse.ok(noticeService.recent());
    }

    /** 첫 화면 팝업. */
    @GetMapping("/popups")
    public ApiResponse<List<NoticeDetail>> popups() {
        return ApiResponse.ok(noticeService.activePopups());
    }

    @GetMapping("/{id}")
    public ApiResponse<NoticeDetail> read(@PathVariable Long id) {
        return ApiResponse.ok(noticeService.read(id));
    }
}
