package project.study.study_project.admin.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import project.study.study_project.domainsetting.support.LineColors;

/** 분야의 노선 색 번호를 바꾸는 요청(V55). */
public record AdminLineColorRequest(
        @NotNull(message = "노선 색 번호를 골라 주세요.")
        @Min(value = 1, message = "노선 색 번호는 1부터입니다.")
        @Max(value = LineColors.COUNT, message = "노선 색 번호는 " + LineColors.COUNT + "까지입니다.")
        Integer lineColor
) {
}
