package project.study.study_project.admin.dto;

/**
 * 배치 스위치 화면 값(SR #367).
 *
 * @param available 토큰이 있어 GitHub에 켜기·끄기를 요청할 수 있는지
 * @param daily     일일 배치 워크플로가 켜져 있는지. GitHub에 물을 수 없으면 null
 * @param code      코드 문제 배치 워크플로가 켜져 있는지. GitHub에 물을 수 없으면 null
 */
public record AdminBatchSwitch(boolean available, Boolean daily, Boolean code) {
}
