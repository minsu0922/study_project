package project.study.study_project.admin.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.admin.dto.AdminBatchSwitch;
import project.study.study_project.admin.service.BatchWorkflowSwitch;
import project.study.study_project.admin.service.BatchWorkflowSwitch.Batch;
import project.study.study_project.global.response.ApiResponse;

/** 배치 켜기·끄기(SR #367). 읽기 전용인 배치 현황({@link AdminBatchController})과 경로를 나눴다. */
@RestController
@RequestMapping("/api/admin/batch-switch")
@RequiredArgsConstructor
public class AdminBatchSwitchController {

    private final BatchWorkflowSwitch batchWorkflowSwitch;

    public record SwitchRequest(@NotNull Boolean enabled) {
    }

    @GetMapping
    public ApiResponse<AdminBatchSwitch> get() {
        return ApiResponse.ok(current());
    }

    @PutMapping("/{batch}")
    public ApiResponse<AdminBatchSwitch> set(@PathVariable Batch batch, @Valid @RequestBody SwitchRequest request) {
        batchWorkflowSwitch.set(batch, request.enabled());
        return ApiResponse.ok(current());
    }

    private AdminBatchSwitch current() {
        return new AdminBatchSwitch(batchWorkflowSwitch.available(),
                batchWorkflowSwitch.active(Batch.DAILY), batchWorkflowSwitch.active(Batch.CODE));
    }
}
