package project.study.study_project.user.support;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;

/**
 * 소셜 계정으로 본인 확인을 마쳤다는 표시. 비밀번호가 없는 회원에게 비밀번호 확인을 대신한다.
 * 같은 브라우저에서만 통하게 세션에 둔다.
 */
public record SocialConfirmation(Long userId, Instant at) implements Serializable {

    private static final String KEY = "socialConfirmation";
    private static final Duration VALID_FOR = Duration.ofMinutes(5);

    public static void mark(HttpServletRequest request, Long userId) {
        request.getSession().setAttribute(KEY, new SocialConfirmation(userId, Instant.now()));
    }

    public static boolean isFresh(HttpServletRequest request, Long userId) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(KEY) instanceof SocialConfirmation c
                && c.userId().equals(userId) && c.at().plus(VALID_FOR).isAfter(Instant.now());
    }
}
