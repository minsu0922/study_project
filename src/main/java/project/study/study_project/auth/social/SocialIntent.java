package project.study.study_project.auth.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import project.study.study_project.user.domain.SocialProvider;

import java.io.Serializable;

/**
 * 제공자에 다녀와서 무엇을 할 것인가(docs/34 「흐름」).
 *
 * <p>연결과 본인 확인은 토큰이 있는 API가 세션에 적어 두고({@link #prepare}) 출발할 때 꺼낸다({@link #take}).
 * 주소의 값만 믿으면 남이 보낸 링크를 누른 사람의 구글 계정이 엉뚱한 회원에게 이어진다.
 *
 * @param userId   로그인이면 {@code null}
 * @param thenLink 본인 확인이 끝나면 이어서 연결할 제공자. 탈퇴하려는 확인이면 {@code null}
 */
record SocialIntent(Kind kind, Long userId, SocialProvider thenLink) implements Serializable {

    enum Kind { LOGIN, LINK, CONFIRM }

    static final SocialIntent LOGIN = new SocialIntent(Kind.LOGIN, null, null);

    /** 인가 요청의 속성 이름. 돌아왔을 때 요청 속성으로도 같은 이름을 쓴다. */
    static final String KEY = "socialIntent";

    private static final String PARAM = "for";

    /** @return 화면이 이동할 주소 */
    String prepare(HttpServletRequest request, SocialProvider provider) {
        request.getSession().setAttribute(KEY, this);
        return "/oauth2/authorization/" + provider.id() + "?" + PARAM + "=" + kind.name();
    }

    /** 적어 둔 것을 꺼내고 지운다. 주소가 가리키는 일과 다르면 버린다 — 연결하다 만 기록이 로그인에 섞이지 않게 한다. */
    static SocialIntent take(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(KEY) instanceof SocialIntent intent)) {
            return LOGIN;
        }
        session.removeAttribute(KEY);
        return intent.kind().name().equals(request.getParameter(PARAM)) ? intent : LOGIN;
    }
}
