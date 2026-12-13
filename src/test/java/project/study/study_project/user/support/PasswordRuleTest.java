package project.study.study_project.user.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordRuleTest {

    @ParameterizedTest
    @MethodSource
    @DisplayName("72바이트까지 받는다 — BCrypt가 그 뒤를 버려 틀린 비밀번호도 통하게 된다")
    void accepts(String value) {
        assertThat(new PasswordRule.Validator().isValid(value, null)).isTrue();
    }

    static Stream<String> accepts() {
        return Stream.of("abcd1234", "a1" + "b".repeat(70), "가".repeat(23) + "a1", null);
    }

    @ParameterizedTest
    @MethodSource
    @DisplayName("짧거나, 영문·숫자가 빠졌거나, 72바이트를 넘으면 거절한다")
    void rejects(String value) {
        assertThat(new PasswordRule.Validator().isValid(value, null)).isFalse();
    }

    static Stream<String> rejects() {
        return Stream.of("", "abcd123", "abcdefgh", "12345678", "a1" + "b".repeat(71), "가".repeat(24) + "a1");
    }
}
