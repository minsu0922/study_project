package project.study.study_project.admin.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.map.dto.AdminStationsResponse;
import project.study.study_project.map.service.AdminStationService;

/** 관리 콘솔 「역 공사」. 권한은 SecurityConfig가 {@code /api/admin/**}에 한꺼번에 건다. */
@RestController
@RequiredArgsConstructor
public class AdminStationController {

    private final AdminStationService service;

    @GetMapping("/api/admin/stations")
    public ApiResponse<AdminStationsResponse> stations() {
        return ApiResponse.ok(service.stations());
    }
}
