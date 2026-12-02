package project.study.study_project.map.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.map.dto.MapResponse;
import project.study.study_project.map.dto.MyStationsResponse;
import project.study.study_project.map.service.MapService;
import project.study.study_project.map.service.MyStationService;
import project.study.study_project.map.service.StationOpenService;

/** 백엔드 기술 노선도. 공개 API이고, 토큰이 있으면 내 진도가 실리고 없으면 0이다. */
@RestController
@RequiredArgsConstructor
public class MapController {

    private final MapService service;
    private final MyStationService myStationService;
    private final StationOpenService openService;

    @GetMapping("/api/map")
    public ApiResponse<MapResponse> map(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(service.map(userId));
    }

    /** 내가 켠 역과 레벨. 로그인이 필요하다(/api/me/**) */
    @GetMapping("/api/me/stations")
    public ApiResponse<MyStationsResponse> mine(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(myStationService.mine(userId));
    }

    /** 공사 중 역이 열리면 알림을 받는다. 두 번 눌러도 한 번만 신청된다 */
    @PutMapping("/api/me/stations/{topicId}/watch")
    public ApiResponse<Void> watch(@AuthenticationPrincipal Long userId, @PathVariable Long topicId) {
        openService.watch(userId, topicId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/me/stations/{topicId}/watch")
    public ApiResponse<Void> unwatch(@AuthenticationPrincipal Long userId, @PathVariable Long topicId) {
        openService.unwatch(userId, topicId);
        return ApiResponse.ok();
    }
}
