package project.study.study_project.user.controller;

import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import project.study.study_project.user.dto.RecoveryCodeResponse;
import project.study.study_project.user.dto.RecoveryCodeIssueRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import project.study.study_project.global.response.ApiResponse;
import project.study.study_project.user.dto.ChangePasswordRequest;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.dto.LoginMethodsResponse;
import project.study.study_project.user.dto.NicknameRequest;
import project.study.study_project.user.dto.NicknameResponse;
import project.study.study_project.user.dto.SuspensionResponse;
import project.study.study_project.user.dto.WithdrawRequest;
import project.study.study_project.user.service.AccountService;
import project.study.study_project.user.service.SocialAccountService;
import project.study.study_project.user.support.SocialConfirmation;

/**
 * 내 계정 — 비밀번호 변경과 탈퇴 (2026-09-08).
 *
 * <p>경로가 {@code /api/me}인 것은 이 프로젝트의 기존 규칙을 따른 것이다. 내 것을 다루는
 * 것은 전부 {@code /api/me/**}에 있고(복습·오답노트·데일리·요약), 그쪽은 보호 경로다.
 * {@code /api/auth/**}는 <b>로그인하지 않은 사람이 두드리는 문</b>이라 성격이 다르다 —
 * 가입·로그인·재발급이 거기 있는 이유이고, 계정 관리가 거기 있으면 안 되는 이유다.
 */
@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
    private final SocialAccountService socialAccountService;

    /** 지금 닉네임. 아직 안 정했으면 {@code nickname}이 null이다. */
    @GetMapping("/nickname")
    public ApiResponse<NicknameResponse> nickname(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(new NicknameResponse(accountService.getNickname(userId)));
    }

    /** 닉네임 설정·변경. 토론에서 글쓴이로 보이는 이름이다. */
    @PutMapping("/nickname")
    public ApiResponse<NicknameResponse> changeNickname(@AuthenticationPrincipal Long userId,
                                                        @Valid @RequestBody NicknameRequest request) {
        return ApiResponse.ok(new NicknameResponse(accountService.changeNickname(userId, request.nickname())));
    }

    /** 내 정지 상태. 마이페이지가 읽는다 — 토론방에 가 보기 전에도 정지를 알 수 있어야 한다. */
    @GetMapping("/suspension")
    public ApiResponse<SuspensionResponse> suspension(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(accountService.getSuspension(userId));
    }

    /** 비밀번호 변경. 지금 비밀번호를 함께 받는다(DTO 주석 참고). */
    @PatchMapping("/password")
    public ApiResponse<Void> changePassword(@AuthenticationPrincipal Long userId,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        accountService.changePassword(userId, request);
        return ApiResponse.ok(null);
    }

    /**
     * 탈퇴 — 계정과 학습 기록을 지운다. <b>되돌릴 수 없다.</b>
     *
     * <p>DELETE에 본문을 싣는다. 규격이 금지하지는 않지만 흔한 모양은 아니라, 굳이 그렇게
     * 한 이유를 적어 둔다 — 비밀번호를 <b>쿼리스트링에 둘 수 없기</b> 때문이다.
     * 주소는 브라우저 기록·서버 접근 로그·리퍼러에 그대로 남는다.
     */
    @DeleteMapping
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal Long userId,
                                      @RequestBody WithdrawRequest request,
                                      HttpServletRequest httpRequest) {
        accountService.withdraw(userId, request, SocialConfirmation.isFresh(httpRequest, userId));
        return ApiResponse.ok(null);
    }

    /** 내 로그인 방법 — 아이디와 비밀번호가 있는지, 어떤 소셜 계정이 연결됐는지(docs/34). */
    @GetMapping("/social")
    public ApiResponse<LoginMethodsResponse> loginMethods(@AuthenticationPrincipal Long userId,
                                                          HttpServletRequest httpRequest) {
        return ApiResponse.ok(socialAccountService.methods(userId, SocialConfirmation.isFresh(httpRequest, userId)));
    }

    /** 소셜 계정 연결 끊기. 잇는 쪽은 구글에 다녀와야 해서 auth 패키지에 있다(SocialController). */
    @DeleteMapping("/social/{provider}")
    public ApiResponse<Void> unlinkSocial(@AuthenticationPrincipal Long userId, @PathVariable String provider) {
        socialAccountService.unlink(userId, SocialProvider.from(provider));
        return ApiResponse.ok(null);
    }

    /** 복구 코드를 발급받은 적이 있는지. 코드 자체는 해시뿐이라 다시 보여 줄 수 없다. */
    @GetMapping("/recovery-code")
    public ApiResponse<Map<String, Boolean>> recoveryCodeStatus(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(Map.of("issued", accountService.hasRecoveryCode(userId)));
    }

    /** 복구 코드 (재)발급 — 원문은 이 응답에서 한 번만 나간다. */
    @PostMapping("/recovery-code")
    public ApiResponse<RecoveryCodeResponse> issueRecoveryCode(
            @AuthenticationPrincipal Long userId,
            @Valid @RequestBody RecoveryCodeIssueRequest request) {
        return ApiResponse.ok(new RecoveryCodeResponse(
                accountService.issueRecoveryCode(userId, request.currentPassword())));
    }
}
