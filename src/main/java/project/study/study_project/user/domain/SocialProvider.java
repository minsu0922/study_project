package project.study.study_project.user.domain;

import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.util.Locale;

/** 소셜 로그인을 맡기는 곳(docs/34). DB에는 이름을 그대로, 주소에는 소문자로 쓴다. */
public enum SocialProvider {
    GOOGLE, KAKAO;

    /** 주소와 Spring Security 등록 이름({@code /oauth2/authorization/google}). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static SocialProvider from(String id) {
        for (SocialProvider provider : values()) {
            if (provider.id().equals(id)) {
                return provider;
            }
        }
        throw new BusinessException(ErrorCode.SOCIAL_005);
    }
}
