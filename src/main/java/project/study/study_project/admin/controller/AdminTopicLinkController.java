package project.study.study_project.admin.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.admin.dto.AdminTopicLinkRequest;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.map.domain.TopicLinkStatus;
import project.study.study_project.map.dto.TopicLinkListResponse;
import project.study.study_project.map.service.TopicLinkCandidateService;
import project.study.study_project.map.service.TopicLinkService;

import java.util.Map;

/** 이어지는 주제 관리 API. 권한은 SecurityConfig가 {@code /api/admin/**}에 한꺼번에 건다. */
@RestController
@RequestMapping("/api/admin/topic-links")
@RequiredArgsConstructor
public class AdminTopicLinkController {

    private final TopicLinkService linkService;
    private final TopicLinkCandidateService candidateService;

    @GetMapping
    public ApiResponse<TopicLinkListResponse> list(@RequestParam(required = false) TopicLinkStatus status) {
        return ApiResponse.ok(linkService.list(status));
    }

    /** 확인 전 주제와 이어질 후보를 AI에게 묻는다. <b>부를 때마다 API 요금이 나온다.</b> */
    @PostMapping("/candidates")
    public ApiResponse<TopicLinkCandidateService.Outcome> findCandidates() {
        return ApiResponse.ok(candidateService.find());
    }

    /** 손으로 잇기. 분야가 같거나 이미 이었거나 상한을 넘으면 409(LINK_002). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Long>> link(@Valid @RequestBody AdminTopicLinkRequest request) {
        return ApiResponse.ok(Map.of("id",
                linkService.linkByHand(request.topicId(), request.otherId(), request.reason())));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<Void> approve(@PathVariable Long id) {
        linkService.approve(id);
        return ApiResponse.ok();
    }

    /** 거절. 승인한 쌍을 거두는 길도 이것이다. */
    @PostMapping("/{id}/reject")
    public ApiResponse<Void> reject(@PathVariable Long id) {
        linkService.reject(id);
        return ApiResponse.ok();
    }
}
