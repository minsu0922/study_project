package project.study.study_project.notice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 관리자 등록·수정. 팝업 기간은 둘 다 비우면 팝업 없음, 둘 다 채우면 팝업이다.
 * published를 빼고 보내면 공개다(칸이 생기기 전 요청과 같은 뜻).
 */
public record NoticeRequest(
        @NotBlank(message = "제목을 입력해 주세요.")
        @Size(max = 200, message = "제목은 200자까지 써요.")
        String title,
        @NotBlank(message = "내용을 입력해 주세요.")
        @Size(max = 20000, message = "내용은 20,000자를 넘을 수 없어요.")
        String content,
        LocalDateTime popupStart,
        LocalDateTime popupEnd,
        boolean pinned,
        Boolean published
) {
    public boolean isPublished() {
        return published == null || published;
    }
}
