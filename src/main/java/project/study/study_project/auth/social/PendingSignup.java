package project.study.study_project.auth.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import project.study.study_project.user.domain.SocialProvider;

import java.io.Serializable;

/** 제공자 확인은 끝났고 닉네임만 남은 사람. 세션이 끝나면(10분) 처음부터 다시 한다. */
record PendingSignup(SocialProvider provider, String providerUserId) implements Serializable {

    private static final String KEY = "socialPendingSignup";

    void save(HttpServletRequest request) {
        request.getSession().setAttribute(KEY, this);
    }

    /** @return 없으면 {@code null} */
    static PendingSignup find(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session == null ? null : (PendingSignup) session.getAttribute(KEY);
    }

    static void clear(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(KEY);
        }
    }
}
