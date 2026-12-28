package project.study.study_project.admin.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.admin.dto.AdminBatchStatus;
import project.study.study_project.admin.dto.AdminCodeBatchStatus;
import project.study.study_project.admin.service.AdminBatchService;
import project.study.study_project.admin.service.AdminCodeBatchService;
import project.study.study_project.global.response.ApiResponse;

/**
 * 배치 현황 — 읽기 전용(2026-09-01 신설, docs/14).
 *
 * <p><b>왜 GET뿐인가.</b> 배치는 GitHub Actions에서 돌아 앱이 즉시 실행할 수 없다. 켜고 끄기만은
 * GitHub에 요청해 할 수 있어 {@link AdminBatchSwitchController}로 나눴다(SR #367).
 * 경로를 {@code /batch-status}로 둔 것도 "여기는 상태만 본다"를 이름으로 못 박으려는 것이다.
 *
 * <p>같은 화면의 "배치로 보내기" 버튼은 {@link AdminGeneratedController}다. 배치를 돌리지 않고
 * 앱이 고친 파일을 저장소에 올리기만 해서, 이 컨트롤러와 나눴다.
 */
@RestController
@RequestMapping("/api/admin/batch-status")
@RequiredArgsConstructor
public class AdminBatchController {

    private final AdminBatchService adminBatchService;
    private final AdminCodeBatchService adminCodeBatchService;

    @GetMapping
    public ApiResponse<AdminBatchStatus> status() {
        return ApiResponse.ok(adminBatchService.getStatus());
    }

    /** 주 1회 코드 문제 배치. 주기와 결과 파일이 일일 배치와 달라 따로 낸다. */
    @GetMapping("/code")
    public ApiResponse<AdminCodeBatchStatus> codeStatus() {
        return ApiResponse.ok(adminCodeBatchService.getStatus());
    }
}
