package project.study.study_project.auth.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;
import project.study.study_project.auth.cookie.LoginCookies;
import project.study.study_project.auth.dto.LoginResponse;
import project.study.study_project.auth.service.AuthService;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.service.SocialAccountService;
import project.study.study_project.user.support.SocialConfirmation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 구글·카카오에 다녀오는 길(docs/34). 위조 방지 값과 서명 확인은 Spring Security가 하고,
 * 여기서는 돌아온 사람을 어디로 보낼지만 정한다.
 *
 * <p>결과는 화면 주소의 {@code ?social=}로, 어느 제공자였는지는 {@code &by=}로 알린다. 토큰은 주소에 싣지 않는다 — 브라우저 기록과 서버 로그에 남는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SocialLoginFlow {

    private final SocialClients clients;
    private final SocialAccountService socialAccountService;
    private final AuthService authService;
    private final LoginCookies loginCookies;

    /** 키가 없으면 아무것도 켜지 않는다. 그때 {@code /oauth2/**}는 없는 주소(404)다. */
    public void configure(HttpSecurity http) throws Exception {
        if (!clients.isEnabled()) {
            return;
        }
        ClientRegistrationRepository registrations = clients.repository();
        // 고유 번호는 ID 토큰에 있어 사용자 정보 주소를 부를 일이 없다. Security 7부터 기본으로 부르는데,
        // 그러면 로그인마다 제공자 호출이 하나 늘고 그 주소가 막히면 로그인이 실패한다
        OidcUserService idTokenOnly = new OidcUserService();
        idTokenOnly.setRetrieveUserInfo(userRequest -> false);
        http.oauth2Login(login -> login
                .loginPage("/login.html")
                .clientRegistrationRepository(registrations)
                .authorizedClientRepository(new DiscardingClientRepository())
                .authorizationEndpoint(endpoint -> endpoint
                        .authorizationRequestResolver(new IntentResolver(registrations))
                        .authorizationRequestRepository(new IntentRequestRepository()))
                .userInfoEndpoint(userInfo -> userInfo.oidcUserService(idTokenOnly))
                .successHandler(this::onSuccess)
                .failureHandler(this::onFailure));
    }

    private void onSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        SocialProvider provider = SocialProvider.from(
                ((OAuth2AuthenticationToken) authentication).getAuthorizedClientRegistrationId());
        String providerUserId = authentication.getName();
        SocialIntent intent = intentOf(request);
        response.sendRedirect(switch (intent.kind()) {
            case LOGIN -> login(request, response, provider, providerUserId);
            case LINK -> link(intent.userId(), provider, providerUserId);
            case CONFIRM -> confirm(request, intent, provider, providerUserId);
        });
    }

    private String login(HttpServletRequest request, HttpServletResponse response,
                         SocialProvider provider, String providerUserId) {
        Optional<Long> userId = socialAccountService.findUserId(provider, providerUserId);
        if (userId.isEmpty()) {
            new PendingSignup(provider, providerUserId).save(request);
            return "/social-signup.html";
        }
        LoginResponse tokens = authService.loginAs(userId.get());
        // 화면은 refresh 쿠키로 access 토큰을 받아 간다. Redis가 죽어 쿠키를 못 주면 로그인을 끝낼 길이 없다.
        if (tokens.refreshToken() == null) {
            return loginPage("unavailable", provider.id());
        }
        loginCookies.issue(request, response, tokens);
        return loginPage("done", provider.id());
    }

    private String link(Long userId, SocialProvider provider, String providerUserId) {
        try {
            socialAccountService.link(userId, provider, providerUserId);
            return myPage("linked", provider.id(), "account");
        } catch (BusinessException e) {
            return myPage("taken", provider.id(), "account");
        }
    }

    private String confirm(HttpServletRequest request, SocialIntent intent, SocialProvider provider,
                           String providerUserId) {
        Long userId = intent.userId();
        if (socialAccountService.findUserId(provider, providerUserId).filter(userId::equals).isEmpty()) {
            return myPage("mismatch", provider.id(), panelOf(intent));
        }
        SocialConfirmation.mark(request, userId);
        if (intent.thenLink() != null) {
            return new SocialIntent(SocialIntent.Kind.LINK, userId, null).prepare(request, intent.thenLink());
        }
        return myPage("confirmed", provider.id(), panelOf(intent));
    }

    private static String loginPage(String result, String providerId) {
        return "/login.html?social=" + result + "&by=" + providerId;
    }

    private static String myPage(String result, String providerId, String panel) {
        return "/mypage.html?social=" + result + "&by=" + providerId + "#" + panel;
    }

    /** 마이페이지에서 안내를 띄울 자리. 탈퇴하려던 사람만 탈퇴 칸으로 돌아간다. */
    private static String panelOf(SocialIntent intent) {
        return intent.kind() == SocialIntent.Kind.CONFIRM && intent.thenLink() == null ? "leave" : "account";
    }

    private void onFailure(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        boolean cancelled = e instanceof OAuth2AuthenticationException oauth
                && "access_denied".equals(oauth.getError().getErrorCode());
        if (!cancelled) {
            log.warn("소셜 로그인 실패: {}", e.getMessage());
        }
        String result = cancelled ? "cancelled" : "failed";
        // 돌아오는 주소의 끝이 제공자다(/login/oauth2/code/google). 모르는 이름은 화면이 거른다.
        String uri = request.getRequestURI();
        String providerId = UriUtils.encode(uri.substring(uri.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
        SocialIntent intent = intentOf(request);
        response.sendRedirect(intent.kind() == SocialIntent.Kind.LOGIN
                ? loginPage(result, providerId) : myPage(result, providerId, panelOf(intent)));
    }

    private static SocialIntent intentOf(HttpServletRequest request) {
        return request.getAttribute(SocialIntent.KEY) instanceof SocialIntent intent ? intent : SocialIntent.LOGIN;
    }

    /** 하려는 일을 인가 요청 하나에 묶는다. 계정을 고르는 화면은 늘 띄운다 — 공용 PC에서 앞사람 계정으로 들어가지 않게 한다. */
    private static final class IntentResolver implements OAuth2AuthorizationRequestResolver {

        private final DefaultOAuth2AuthorizationRequestResolver delegate;

        IntentResolver(ClientRegistrationRepository registrations) {
            this.delegate = new DefaultOAuth2AuthorizationRequestResolver(registrations,
                    OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
            this.delegate.setAuthorizationRequestCustomizer(
                    b -> b.additionalParameters(params -> params.put("prompt", "select_account")));
        }

        @Override
        public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
            return withIntent(delegate.resolve(request), request);
        }

        @Override
        public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registrationId) {
            return withIntent(delegate.resolve(request, registrationId), request);
        }

        private OAuth2AuthorizationRequest withIntent(OAuth2AuthorizationRequest resolved, HttpServletRequest request) {
            if (resolved == null) {
                return null;
            }
            SocialIntent intent = SocialIntent.take(request);
            return OAuth2AuthorizationRequest.from(resolved)
                    .attributes(attributes -> attributes.put(SocialIntent.KEY, intent)).build();
        }
    }

    /** 돌아온 요청에서 인가 요청을 꺼낼 때, 묶어 둔 일을 요청 속성으로 옮긴다. 성공·실패 처리기는 인가 요청을 볼 수 없다. */
    private static final class IntentRequestRepository
            implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

        private final HttpSessionOAuth2AuthorizationRequestRepository delegate =
                new HttpSessionOAuth2AuthorizationRequestRepository();

        @Override
        public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
            return delegate.loadAuthorizationRequest(request);
        }

        @Override
        public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                             HttpServletRequest request, HttpServletResponse response) {
            delegate.saveAuthorizationRequest(authorizationRequest, request, response);
        }

        @Override
        public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                     HttpServletResponse response) {
            OAuth2AuthorizationRequest removed = delegate.removeAuthorizationRequest(request, response);
            if (removed != null) {
                request.setAttribute(SocialIntent.KEY, removed.getAttribute(SocialIntent.KEY));
            }
            return removed;
        }
    }

    /** 제공자의 토큰을 버린다. 본인 확인 말고는 쓸 일이 없고, 기본 구현은 로그인한 사람마다 메모리에 계속 쌓는다. */
    private static final class DiscardingClientRepository implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String registrationId,
                                                                         Authentication principal,
                                                                         HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
            // 일부러 비워 둔다
        }

        @Override
        public void removeAuthorizedClient(String registrationId, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {
            // 저장하지 않으므로 지울 것이 없다
        }
    }
}
