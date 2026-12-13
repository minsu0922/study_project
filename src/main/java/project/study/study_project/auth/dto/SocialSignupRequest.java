package project.study.study_project.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import project.study.study_project.user.support.NicknameRule;

/** 소셜 계정으로 처음 온 사람의 가입. 누구인지는 세션이 기억하고 나머지만 받는다. 규칙은 {@link SignupRequest}와 같다. */
public record SocialSignupRequest(
        @NotBlank(message = "닉네임은 필수예요.")
        @Pattern(regexp = NicknameRule.PATTERN, message = NicknameRule.MESSAGE)
        String nickname,

        @AssertTrue(message = SignupRequest.AGREE_MESSAGE)
        boolean agreed
) {
}
