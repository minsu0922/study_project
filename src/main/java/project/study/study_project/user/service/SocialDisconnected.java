package project.study.study_project.user.service;

import project.study.study_project.user.domain.SocialProvider;

/** 소셜 계정이 회원에게서 떨어졌다(연결 끊기·탈퇴·강제 탈퇴). 이벤트인 이유는 {@link PasswordChanged}와 같다. */
public record SocialDisconnected(SocialProvider provider, String providerUserId) {
}
