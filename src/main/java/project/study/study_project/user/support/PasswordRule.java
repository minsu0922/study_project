package project.study.study_project.user.support;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * 새로 정하는 비밀번호의 규칙 — 가입·변경·재설정이 함께 쓴다. 화면의 같은 규칙은 js/field-check.js에 있다.
 * 로그인과 본인 확인에는 붙이지 않는다. 규칙이 바뀌기 전에 정한 비밀번호도 통해야 한다.
 */
@Constraint(validatedBy = PasswordRule.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface PasswordRule {

    String message() default "비밀번호는 8자 이상이며 영문과 숫자를 포함해야 해요. 영문은 72자, 한글은 24자까지 쓸 수 있어요.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<PasswordRule, String> {

        private static final String PATTERN = "^(?=.*[A-Za-z])(?=.*\\d).{8,}$";

        /** BCrypt는 72바이트 뒤를 버린다. 더 길게 받으면 뒤쪽이 틀려도 로그인된다. */
        private static final int MAX_BYTES = 72;

        /** 빈 값은 {@code @NotBlank}가 본다. */
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null || value.matches(PATTERN)
                    && value.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
        }
    }
}
