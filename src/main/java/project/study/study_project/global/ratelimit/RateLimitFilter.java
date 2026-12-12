package project.study.study_project.global.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.ErrorResponseWriter;

import java.io.IOException;
import java.util.Set;

/**
 * 요청 제한 필터 — 로드맵 3. 설계는 docs/09, 결정 배경은 ADR-0003.
 *
 * <p><b>왜 필터인가(인터셉터·AOP가 아니라)</b>: 제한에 걸린 요청은 컨트롤러·서비스·DB에
 * 아예 도달하지 못하게 입구에서 끊는 게 목적이다. 필터는 서블릿 처리 파이프라인의 가장
 * 바깥 층이라 차단 비용이 최소다(Redis 왕복 1회뿐).
 *
 * <p><b>왜 JWT 필터 뒤에 두나</b>: 로그인 사용자는 IP가 아니라 <b>사용자 id로 세는 게</b>
 * 공정하기 때문(회사·학교는 수백 명이 IP 하나를 공유한다 — NAT). 사용자를 알려면 토큰이
 * 먼저 해석돼 있어야 한다. 그 대가로 제한 전에 JWT 검증 비용을 치르지만, HMAC 검증은
 * 메모리 연산이라 충분히 싸다.
 *
 * <p><b>거부 응답</b>: 429 Too Many Requests + {@code Retry-After} 헤더(표준, RFC 6585) +
 * 공통 응답 봉투의 {@code COMMON_429}. 필터 단계라 @RestControllerAdvice가 못 잡으므로
 * JwtAuthenticationEntryPoint와 같은 방식으로 JSON을 직접 쓴다.
 *
 * <p>JwtAuthenticationFilter와 같은 이유로 @Component를 붙이지 않고 SecurityConfig에서
 * 직접 생성한다(서블릿 컨테이너 자동 등록으로 인한 이중 실행 방지).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /**
     * 엄격한 auth 정책을 적용할 경로 (전부 POST).
     * 로그인·회원가입·재발급만 — 이들은 자격 증명을 "맞혀 볼 수 있는" 공격 표면이다.
     * 로그아웃은 맞혀서 얻을 게 없으므로 일반 api 정책으로 충분하다.
     */
    private static final Set<String> AUTH_PATHS =
            Set.of("/api/auth/login", "/api/auth/signup", "/api/auth/refresh",
                    // 복구 코드 대입도 로그인 대입과 같은 공격이라 같은 정책(IP당 분당 5회)을 건다
                    "/api/auth/password-reset", "/api/auth/social/signup");

    /**
     * 글·댓글·답글·문의 작성 경로. 수정·삭제는 넣지 않는다 — 도배는 새 글을 쓰는 데서만 난다.
     * 글과 댓글이 한 통을 나눠 쓴다. 통을 따로 두면 번갈아 써서 한도의 두 배를 올릴 수 있다.
     */
    private static final Set<String> WRITE_PATHS = Set.of("/api/me/comments", "/api/me/posts", "/api/me/inquiries");

    /**
     * 로그인한 사람에게 지금 비밀번호를 다시 묻는 요청(비밀번호 변경, 복구 코드 발급, 탈퇴, 소셜 연결).
     * 빼앗은 토큰으로 비밀번호를 맞혀 볼 수 있는 자리라 로그인과 같은 한도를 건다.
     * 모두 한 통을 나눠 쓴다. 통을 따로 두면 번갈아 물어 한도를 몇 배로 늘린다.
     */
    private static final Set<String> PASSWORD_CHECKS =
            Set.of("PATCH /api/me/password", "POST /api/me/recovery-code", "DELETE /api/me",
                    "POST /api/me/social/google/link", "POST /api/me/social/kakao/link");

    private final TokenBucketRateLimiter rateLimiter;
    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(TokenBucketRateLimiter rateLimiter,
                           RateLimitProperties properties,
                           ObjectMapper objectMapper) {
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * API 요청에만 적용한다. 정적 파일(HTML/CSS/JS)·Swagger는 서버 자원을 거의 안 쓰고,
     * 여기서 걸리면 "페이지 자체가 안 열리는" 과잉 차단이 되므로 제외.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !properties.isEnabled() || !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        boolean isAuthPath = "POST".equals(request.getMethod())
                && AUTH_PATHS.contains(request.getRequestURI());

        RateLimitPolicy policy;
        String bucketKey;
        if (isAuthPath) {
            // 인증 경로는 "아직 누군지 모르는" 요청이므로 IP로 셀 수밖에 없다.
            // (공격자는 로그인 전이니 사용자 id가 없다)
            policy = properties.getAuthPolicy();
            bucketKey = "ip:" + clientIp(request);
        } else {
            boolean isCommentWrite = "POST".equals(request.getMethod())
                    && WRITE_PATHS.contains(request.getRequestURI());
            Long userId = authenticatedUserId();
            // 로그인하지 않은 요청은 뒤에서 401로 끝나 비밀번호를 대조하지 않는다. 같은 IP의 로그인 한도를 쓰지 않게 뺀다.
            boolean isPasswordCheck = userId != null
                    && PASSWORD_CHECKS.contains(request.getMethod() + " " + request.getRequestURI());
            policy = isPasswordCheck ? properties.getAuthPolicy()
                    : isCommentWrite ? properties.getCommentPolicy() : properties.getApiPolicy();
            // 로그인 사용자는 id로(NAT 뒤 다수 사용자의 공정성 + IP를 바꿔도 한도 회피 불가),
            // 비로그인은 IP로 센다.
            bucketKey = (userId != null) ? "user:" + userId : "ip:" + clientIp(request);
        }

        RateLimitResult result = rateLimiter.tryConsume(bucketKey, policy);
        if (result.allowed()) {
            filterChain.doFilter(request, response);
            return;
        }

        // 429 + Retry-After: "언제 다시 와도 되는지"까지 알려 주는 게 표준 매너다.
        // 잘 만든 클라이언트는 이 값을 보고 백오프(대기 후 재시도)한다.
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()));
        ErrorResponseWriter.write(response, objectMapper, ErrorCode.COMMON_429);
    }

    /** 인증된 사용자 id. JwtAuthenticationFilter가 principal에 심어 둔 값(Long). 미인증이면 null. */
    private Long authenticatedUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        // 이 필터는 AnonymousAuthenticationFilter보다 앞이라 미인증이면 auth가 null이다.
        // (익명 토큰이 들어오는 경우까지 방어적으로 principal 타입을 확인한다)
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof Long userId) {
            return userId;
        }
        return null;
    }

    /**
     * 클라이언트 IP. X-Forwarded-For는 <b>직접 붙은 상대가 믿는 프록시일 때만</b> 읽는다
     * ({@code ratelimit.trusted-proxies}). 그 밖에는 클라이언트가 마음대로 적어 보낼 수 있는 값이다.
     *
     * <p>헤더는 오른쪽부터 읽어 믿는 프록시가 아닌 첫 값을 고른다. 프록시는 자기가 본 상대를
     * 오른쪽 끝에 덧붙이므로, 왼쪽 값들은 클라이언트가 미리 적어 보낸 것일 수 있다.
     */
    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || !properties.getTrustedProxies().contains(remote)) {
            return remote;
        }
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (!hop.isEmpty() && !properties.getTrustedProxies().contains(hop)) {
                return hop;
            }
        }
        return remote;
    }
}
