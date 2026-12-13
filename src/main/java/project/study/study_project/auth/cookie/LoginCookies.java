package project.study.study_project.auth.cookie;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import project.study.study_project.auth.dto.LoginResponse;
import project.study.study_project.auth.gate.AdminGateCookie;

/**
 * 로그인하면 함께 나가는 쿠키 둘 — 관리 화면 출입증과 refresh 토큰. 로그인하는 길이 여럿이라 한 곳에 모았다.
 *
 * <p>관리자가 아니면 옛 출입증을 지운다. 같은 브라우저에서 계정을 바꿨을 때 관리 화면이 계속 열리지 않게 한다.
 * 서비스가 아니라 웹 계층에서 부른다 — 쿠키는 HTTP의 물건이라 {@code AuthService}는 토큰만 만든다.
 */
@Component
@RequiredArgsConstructor
public class LoginCookies {

    private final AdminGateCookie adminGateCookie;
    private final RefreshTokenCookie refreshTokenCookie;

    public void issue(HttpServletRequest request, HttpServletResponse response, LoginResponse tokens) {
        adminGateCookie.issue(request, response, tokens.accessToken());
        refreshTokenCookie.issue(request, response, tokens.refreshToken());
    }

    public void clear(HttpServletRequest request, HttpServletResponse response) {
        adminGateCookie.clear(request, response);
        refreshTokenCookie.clear(request, response);
    }
}
