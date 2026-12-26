package project.study.study_project.auth.config;

import project.study.study_project.global.config.JwtAuthenticationEntryPoint;
import project.study.study_project.global.config.JwtAccessDeniedHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import project.study.study_project.auth.AdminAuthorizationManager;
import project.study.study_project.auth.gate.AdminGateCookie;
import project.study.study_project.auth.gate.AdminGateFilter;
import project.study.study_project.auth.jwt.JwtAuthenticationFilter;
import project.study.study_project.auth.jwt.JwtTokenProvider;
import project.study.study_project.auth.service.RefreshTokenStore;
import project.study.study_project.auth.social.SocialLoginFlow;
import project.study.study_project.global.ratelimit.RateLimitFilter;
import project.study.study_project.global.ratelimit.RateLimitProperties;
import project.study.study_project.global.ratelimit.TokenBucketRateLimiter;

/**
 * Spring Security 설정 — 경로별 접근 규칙과 JWT 필터/실패 처리기를 조립한다. 설계는 docs/06.
 *
 * <p>핵심 결정:
 * <ul>
 *   <li><b>Stateless</b>: 로그인 상태를 세션에 두지 않는다. 매 요청의 JWT만으로 인증을 판단한다.
 *       세션은 소셜 로그인이 제공자에 다녀오는 동안(길어야 10분)만 쓴다(docs/34).
 *   <li><b>CSRF 비활성화</b>: CSRF는 브라우저가 쿠키를 자동 전송해서 생기는 공격이다. API는
 *       Authorization 헤더의 토큰만 본다. 쿠키를 자격으로 받는 곳은 재발급·로그아웃뿐이고
 *       그 쿠키는 SameSite=Strict라 다른 사이트의 요청에 실리지 않는다(RefreshTokenCookie).
 *   <li><b>폼로그인/httpBasic 비활성화</b>: 로그인은 JSON API(/api/auth/login)로만 한다.
 * </ul>
 */
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtTokenProvider jwtTokenProvider;
    /** 비밀번호 변경·탈퇴로 끊긴 토큰인지 JWT 필터가 묻는다. */
    private final RefreshTokenStore refreshTokenStore;
    private final JwtAuthenticationEntryPoint authenticationEntryPoint; // 미인증 → AUTH_003
    private final JwtAccessDeniedHandler accessDeniedHandler;           // 권한부족 → AUTH_004
    // 요청 제한(로드맵 3) — RateLimitFilter 조립 재료
    private final TokenBucketRateLimiter rateLimiter;
    private final RateLimitProperties rateLimitProperties;
    private final ObjectMapper objectMapper;
    /** 관리 화면(정적 파일) 출입증 — 헤더로는 못 막는 자리를 쿠키로 막는다. */
    private final AdminGateCookie adminGateCookie;
    private final AdminAuthorizationManager adminAuthorizationManager;

    /**
     * 브라우저가 이 사이트에서 불러도 되는 곳의 목록(CSP).
     *
     * <p>화면이 인라인 스크립트로 짜여 있어 {@code 'unsafe-inline'}을 뺄 수 없다. 그래서 주입된 스크립트의
     * 실행 자체는 막지 못한다. 막는 것은 그 다음이다 — 바깥 서버로 요청을 보내거나({@code connect-src},
     * {@code img-src}, {@code form-action}) 바깥 스크립트를 끌어오는 일.
     * jsdelivr는 marked·DOMPurify(document.html)와 글꼴(style.css)을 받는 곳이다.
     */
    private static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net",
            "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net",
            "font-src 'self' data: https://cdn.jsdelivr.net",
            "img-src 'self' data:",
            "connect-src 'self'",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    @Bean
    // SocialLoginFlow를 필드로 두면 여기서 만드는 PasswordEncoder와 서로 기다린다(순환 참조)
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SocialLoginFlow socialLoginFlow) throws Exception {
        http
                // REST + 토큰 기반이라 불필요한 기본 기능들을 끈다.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                // 로그인 상태를 세션에 두지 않는다(토큰만으로 판단). STATELESS로 하면 토큰이 실린 요청마다 세션 번호가
                // 바뀌어, 요청이 한꺼번에 나가는 화면에서 소셜 본인 확인 기록(SocialConfirmation)을 잃는다.
                .securityContext(context -> context.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY)))
                // 경로별 접근 권한 (docs/06 표와 일치)
                .authorizeHttpRequests(auth -> auth
                        // 공개: 프론트 정적 파일(HTML/CSS/JS). "화면은 누구나 열 수 있고,
                        // 화면 속 데이터(API)만 토큰으로 보호한다" — 페이지를 잠그면 로그인
                        // 화면 자체도 못 여는 모순이 생기므로 정적 리소스는 전부 연다.
                        .requestMatchers("/", "/*.html", "/css/**", "/js/**", "/images/**", "/favicon.ico", "/robots.txt").permitAll()
                        // 관리 화면(/admin/**)은 위 규칙의 <예외>다. 여기서 permitAll인 것은
                        // 검사를 안 한다는 뜻이 아니라, 검사를 AdminGateFilter가 한다는 뜻이다.
                        // 왜 Spring Security에 맡기지 않나: 이 규칙들은 Authorization 헤더의
                        // JWT를 보는데, 브라우저가 HTML·JS 파일을 받아 갈 때는 그 헤더를 붙일
                        // 방법이 없다(우리 자바스크립트가 끼어들 자리가 없다). 그래서 파일은
                        // 브라우저가 알아서 들고 오는 쿠키로 막는다(AdminGateCookie 주석).
                        .requestMatchers("/admin/**").permitAll()
                        // 공개: 회원가입/로그인/재발급/로그아웃 — 재발급·로그아웃은 만료된 access를
                        // 가진 사용자가 쓰는 기능이라 인증을 요구하면 모순이다(자격 증명은 바디의 refresh 토큰)
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/signup", "/api/auth/login",
                                "/api/auth/refresh", "/api/auth/logout",
                                "/api/auth/password-reset", "/api/auth/social/signup").permitAll()
                        // 공개: 가입 화면이 아이디·닉네임을 쓸 수 있는지 묻는다. 아직 계정이 없는 사람이
                        // 부르는 주소라 인증을 요구할 수 없다.
                        .requestMatchers(HttpMethod.GET, "/api/auth/availability", "/api/auth/social").permitAll()
                        // 공개: 문서/퀴즈 읽기
                        // /api/quiz/** 로 넓힌 것은 2026-08-29 — 문제 목록에서 한 건을 골라
                        // 들어오는 GET /api/quiz/{id}가 생겼다(docs/18). 이 클래스가 세운 원칙
                        // "화면과 문제는 누구나, 채점만 로그인"이 그대로 적용되는 자리다.
                        .requestMatchers(HttpMethod.GET, "/api/documents/**", "/api/quiz/**", "/api/quiz",
                                "/api/interview-cards", "/api/interview-cards/domains").permitAll()
                        // 공개: 분야 목록(8번 작업) — 문서 목록·자유 퀴즈·오답노트가 로그인 전에도
                        // 분야 필터를 그린다. 막히면 401이 나서 화면 필터가 조용히 예전 하드코딩
                        // 폴백으로만 도는데, 그 폴백은 "요청 실패에 대비한 안전망"이지 정상 경로가
                        // 아니다 — 여기를 열지 않으면 사실상 항상 폴백만 쓰이는 셈이 된다.
                        .requestMatchers(HttpMethod.GET, "/api/domains").permitAll()
                        // 공개: 랜딩(비로그인 첫 화면)이 부르는 집계 — "문제 N개 · 문서 M편".
                        // 여기가 막히면 401이 나가고, 정작 <로그인하지 않은 사람>이 아무 숫자도
                        // 못 본다. 개발자는 대개 로그인한 상태로 확인하므로 손으로는 안 걸린다 —
                        // PublicStatsIntegrationTest가 이 자리를 지킨다.
                        // 새는 것이 없는 이유: 문제의 내용이 아니라 개수뿐이고, 내용은 이미
                        // 위 줄에서 공개다("화면과 문제는 누구나, 채점만 로그인").
                        .requestMatchers(HttpMethod.GET, "/api/stats").permitAll()
                        // 공개: 문제 목록(2026-10-18). 비로그인에게는 "로그인이 필요합니다" 한 줄만 보여서,
                        // 가입 전에 어떤 문제가 있는지 훑어볼 길이 없었다. 비로그인이면 userId가 null이라
                        // 풀이 기록 쪽 조건이 아무것도 안 맞아 모든 줄이 "안 푼 문제"로 나온다
                        // (ProblemRepository.findListForUser). 새는 것은 위 /api/quiz/**와 같은 수준이다.
                        .requestMatchers(HttpMethod.GET, "/api/problems").permitAll()
                        // 공개: 학습 로드맵(2026-10-20). 코스와 단계 문제는 누구나 보고, 비로그인이면
                        // 진도가 0으로 나온다. 시작·그만두기는 /api/me/** 아래라 로그인이 필요하다.
                        .requestMatchers(HttpMethod.GET, "/api/learning-paths", "/api/learning-paths/**").permitAll()
                        // 공개: 백엔드 기술 노선도. 비로그인이면 진도가 0이다(userId가 null이면 진도 쿼리를 건너뛴다).
                        .requestMatchers(HttpMethod.GET, "/api/map").permitAll()
                        // 공개: 공지사항. 쓰기는 /api/admin/notices 아래다.
                        .requestMatchers(HttpMethod.GET, "/api/notices", "/api/notices/**").permitAll()
                        // 공개: 기록을 남기지 않는 채점(2026-09-08). 원칙이 "채점만 로그인"에서
                        // <기록만 로그인>으로 좁아진 자리다 — 왜 좁혔는지는 QuizService.check에 적었다.
                        // 한 줄로: 첫 화면이 "가입 없이 풀어보기"라고 약속해 놓고 서버가 그것을
                        // 지키지 않고 있었다. 로그인이 실제로 여는 것은 이력·복습·오늘의 퀴즈다.
                        //
                        // <submit과 경로를 나눈 것이 이 규칙의 핵심>이다. 한 경로에 "저장할까요"
                        // 플래그를 뒀다면 인증 여부를 바디로 갈라야 하는데, 여기 적힌 규칙은
                        // 바디를 읽지 못한다. 경로가 다르면 그 사고가 있을 자리가 없다.
                        .requestMatchers(HttpMethod.POST, "/api/quiz/*/check",
                                "/api/quiz/*/model-answer").permitAll()
                        // 공개: API 문서(Swagger)
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                        // 공개: 상태 점검. 오케스트레이터(도커 HEALTHCHECK 등)가 부르는 자리라
                        // 토큰을 줄 수 있는 주체가 없다 — 인증을 걸면 "살았니?"에 영영 401이 돌아온다.
                        // 새는 것이 없는 이유는 응답이 {"status":"UP"} 한 줄이기 때문이다.
                        // 어느 부품이 죽었는지(상세)는 application.yml의 show-details=when-authorized가
                        // ADMIN에게만 보여 준다 — 즉 <경로는 열되 내용은 잠근> 이중 구조다.
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        // 나머지 actuator(info 및 앞으로 열게 될 것들)는 관리자만. 지금 열린 것은
                        // info뿐이라 당장 감출 것이 크지 않지만, 기본을 "잠금"으로 둬야 노출 목록에
                        // 한 줄 추가하는 순간 함께 공개되는 사고가 나지 않는다.
                        .requestMatchers("/actuator/**").access(adminAuthorizationManager)
                        // 보호: 답안 제출 / 내 정보(오답노트 등)
                        .requestMatchers(HttpMethod.POST, "/api/quiz/submit").authenticated()
                        .requestMatchers("/api/me/**").authenticated()
                        // 관리자 전용: 콘텐츠 등록/수정/삭제·대시보드. 토큰의 role 클레임이 ADMIN이고
                        // <지금 DB의 권한도> ADMIN이어야 한다(AdminAuthorizationManager) — 토큰만 보면
                        // 관리자에서 내린 사람이 토큰이 만료될 때까지 계속 들어온다.
                        // 경로 한 곳에서 일괄 통제 — admin 컨트롤러에 API를 추가해도 권한이 자동 적용된다.
                        .requestMatchers("/api/admin/**").access(adminAuthorizationManager)
                        // 나머지 API는 기본적으로 인증 요구
                        .requestMatchers("/api/**").authenticated()
                        // /api/ 밖은 연다. 거기 있는 것은 정적 파일뿐이고(컨트롤러는 전부 /api/ 아래),
                        // 잠가 두면 없는 주소를 친 사람이 404 화면 대신 401 JSON 원문을 본다.
                        // /api/ 밖에 컨트롤러를 만들면 기본이 공개다 — 그때는 위에 규칙을 따로 적는다.
                        .anyRequest().permitAll())
                // 인증/인가 실패를 공통 응답 봉투로 변환
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                // JWT 필터를 아이디/비번 인증 필터 자리 앞에 끼워 넣는다(토큰을 먼저 해석).
                .addFilterBefore(new JwtAuthenticationFilter(jwtTokenProvider, refreshTokenStore),
                        UsernamePasswordAuthenticationFilter.class)
                // 요청 제한 필터(로드맵 3)는 JWT 필터 "뒤" — 로그인 사용자를 IP가 아니라
                // 사용자 id로 세기 위해 토큰 해석이 먼저 필요하다(상세: RateLimitFilter 주석).
                // 필터를 @Component/@Bean으로 두지 않고 여기서 직접 생성하는 이유는
                // JwtAuthenticationFilter와 동일(서블릿 이중 등록 방지).
                .addFilterAfter(new RateLimitFilter(rateLimiter, rateLimitProperties, objectMapper),
                        JwtAuthenticationFilter.class)
                // 관리 화면 출입증 검사 — 정적 파일 요청이라 JWT 필터보다 앞이든 뒤든 상관없지만,
                // "인증 해석 → 출입 판정" 순서가 읽기 자연스러워 뒤에 둔다. 이 필터는
                // /admin/** 에만 반응하고(shouldNotFilter) 나머지 요청은 그냥 통과시킨다.
                .addFilterAfter(new AdminGateFilter(adminGateCookie), JwtAuthenticationFilter.class);

        socialLoginFlow.configure(http);

        return http.build();
    }

    /**
     * 비밀번호 해시 인코더. BCrypt는 일부러 느리게 설계돼 무차별 대입에 강하고,
     * 매번 다른 salt가 자동으로 붙어 같은 비밀번호도 저장 해시가 달라진다.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
