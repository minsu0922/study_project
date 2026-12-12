package project.study.study_project.user.dto;

import project.study.study_project.user.domain.SocialProvider;

import java.util.List;

/**
 * 내 로그인 방법 — 마이페이지의 계정 줄이 이것으로 갈린다.
 *
 * @param username  소셜로 가입했으면 {@code null}
 * @param confirmed 소셜 계정으로 본인 확인을 마친 지 5분이 안 됐는가. 비밀번호가 없는 회원의 탈퇴에 쓴다
 */
public record LoginMethodsResponse(String username, boolean hasPassword, List<SocialProvider> linked,
                                   boolean confirmed) {
}
