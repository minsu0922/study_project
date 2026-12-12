package project.study.study_project.auth.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import project.study.study_project.auth.cookie.RefreshTokenCookie;
import project.study.study_project.auth.dto.LoginResponse;
import project.study.study_project.auth.gate.AdminGateCookie;
import project.study.study_project.auth.service.AuthService;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.dto.LoginMethodsResponse;
import project.study.study_project.user.dto.NicknameRequest;
import project.study.study_project.user.service.AccountService;
import project.study.study_project.user.service.SocialAccountService;
import project.study.study_project.user.support.SocialConfirmation;

import java.util.List;

/** 소셜 로그인에서 화면이 부르는 API(docs/34). 구글에 다녀오는 길은 {@link SocialLoginFlow}에 있다. */
@RestController
@RequiredArgsConstructor
public class SocialController {

    private final SocialClients clients;
    private final AuthService authService;
    private final AccountService accountService;
    private final SocialAccountService socialAccountService;
    private final AdminGateCookie adminGateCookie;
    private final RefreshTokenCookie refreshTokenCookie;

    /**
     * @param providers 지금 쓸 수 있는 제공자. 화면은 여기 있는 버튼만 그린다
     * @param pending   확인을 마치고 닉네임만 남은 제공자. 없으면 {@code null}
     */
    public record SocialState(List<SocialProvider> providers, SocialProvider pending) {
    }

    /** @param url 화면이 이동할 주소 */
    public record SocialStart(String url) {
    }

    /** @param currentPassword 비밀번호가 있는 회원만 보낸다 */
    public record LinkRequest(String currentPassword) {
    }

    @GetMapping("/api/auth/social")
    public ApiResponse<SocialState> state(HttpServletRequest request) {
        PendingSignup pending = PendingSignup.find(request);
        return ApiResponse.ok(new SocialState(clients.providers(), pending == null ? null : pending.provider()));
    }

    /** 닉네임을 받아 가입을 끝낸다. 쿠키는 아이디 가입과 같게 다룬다(AuthController.signup). */
    @PostMapping("/api/auth/social/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<LoginResponse> signup(@Valid @RequestBody NicknameRequest body,
                                             HttpServletRequest request, HttpServletResponse response) {
        PendingSignup pending = PendingSignup.find(request);
        if (pending == null) {
            throw new BusinessException(ErrorCode.SOCIAL_001);
        }
        LoginResponse tokens = authService.signupWithSocial(
                pending.provider(), pending.providerUserId(), body.nickname());
        PendingSignup.clear(request);
        adminGateCookie.issue(request, response, tokens.accessToken());
        refreshTokenCookie.issue(request, response, tokens.refreshToken());
        return ApiResponse.ok(tokens);
    }

    /** 연결 시작. 지금 비밀번호를 묻는다 — 잠깐 비운 자리에서 남이 자기 구글 계정을 붙이면 비밀번호를 바꿔도 계속 들어온다. */
    @PostMapping("/api/me/social/{provider}/link")
    public ApiResponse<SocialStart> link(@AuthenticationPrincipal Long userId, @PathVariable String provider,
                                         @RequestBody LinkRequest body, HttpServletRequest request) {
        SocialProvider target = requireAvailable(provider);
        LoginMethodsResponse me = socialAccountService.methods(userId, SocialConfirmation.isFresh(request, userId));
        if (!me.hasPassword() && !me.confirmed()) {
            // 비밀번호가 없으면 이미 연결한 제공자로 먼저 확인하고, 돌아오는 길에 이어서 연결한다
            SocialProvider known = me.linked().stream().filter(clients.providers()::contains).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.SOCIAL_005));
            return start(request, new SocialIntent(SocialIntent.Kind.CONFIRM, userId, target), known);
        }
        accountService.verifyOwner(userId, body.currentPassword(), me.confirmed());
        return start(request, new SocialIntent(SocialIntent.Kind.LINK, userId, null), target);
    }

    /** 비밀번호가 없는 회원의 본인 확인 시작. */
    @PostMapping("/api/me/social/{provider}/confirm")
    public ApiResponse<SocialStart> confirm(@AuthenticationPrincipal Long userId, @PathVariable String provider,
                                            HttpServletRequest request) {
        return start(request, new SocialIntent(SocialIntent.Kind.CONFIRM, userId, null), requireAvailable(provider));
    }

    private static ApiResponse<SocialStart> start(HttpServletRequest request, SocialIntent intent, SocialProvider via) {
        return ApiResponse.ok(new SocialStart(intent.prepare(request, via)));
    }

    private SocialProvider requireAvailable(String providerId) {
        SocialProvider provider = SocialProvider.from(providerId);
        if (!clients.providers().contains(provider)) {
            throw new BusinessException(ErrorCode.SOCIAL_005);
        }
        return provider;
    }
}
