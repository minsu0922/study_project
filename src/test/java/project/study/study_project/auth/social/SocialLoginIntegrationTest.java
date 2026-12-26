package project.study.study_project.auth.social;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import project.study.study_project.TestFixtures;
import project.study.study_project.auth.cookie.RefreshTokenCookie;
import project.study.study_project.auth.jwt.JwtTokenProvider;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.SocialAccount;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.repository.SocialAccountRepository;
import project.study.study_project.user.repository.UserRepository;
import project.study.study_project.user.service.SocialDisconnected;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 소셜 로그인(docs/34) — 가짜 제공자에 실제로 다녀오며 가입·로그인·연결·탈퇴를 확인한다. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@RecordApplicationEvents
@Transactional
class SocialLoginIntegrationTest {

    @TestConfiguration
    static class PracticeProviderConfig {

        @Bean
        PracticeProvider practiceProvider() throws Exception {
            return new PracticeProvider();
        }

        @Bean
        @Primary
        SocialClients practiceClients(PracticeProvider practice) {
            return new SocialClients(Arrays.stream(SocialProvider.values())
                    .map(p -> practice.imitate(SocialClients.template(p).clientId("none").build())).toList());
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired PracticeProvider practice;
    @Autowired ApplicationEvents events;
    @Autowired ObjectMapper objectMapper;
    @Autowired TestFixtures fixtures;
    @Autowired UserRepository userRepository;
    @Autowired SocialAccountRepository socialAccountRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired EntityManager entityManager;

    private final MockHttpSession session = new MockHttpSession();
    private final String sub = "Sub-" + UUID.randomUUID();

    @Test
    @DisplayName("제공자에는 고유 번호만 달라고 하고, 계정을 늘 고르게 한다")
    void asksForNothingButTheId() throws Exception {
        MultiValueMap<String, String> params = start("/oauth2/authorization/google");

        assertThat(params.getFirst("scope")).isEqualTo("openid");
        assertThat(params.getFirst("prompt")).isEqualTo("select_account");
        assertThat(params.getFirst("redirect_uri")).isEqualTo("http://localhost/login/oauth2/code/google");
    }

    @Test
    @DisplayName("처음 온 사람은 닉네임만 정하면 가입되고, 다음부터는 바로 로그인된다")
    void firstVisitSignsUpThenLogsIn() throws Exception {
        visit("/oauth2/authorization/google", sub).andExpect(redirectedUrl("/social-signup.html"));
        mockMvc.perform(get("/api/auth/social").session(session))
                .andExpect(jsonPath("$.data.providers[0]").value("GOOGLE"))
                .andExpect(jsonPath("$.data.pending").value("GOOGLE"));

        String nickname = nickname();
        signup(nickname).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(cookie().exists(RefreshTokenCookie.NAME));

        User user = userRepository.findById(linkedUserId()).orElseThrow();
        assertThat(user.getNickname()).isEqualTo(nickname);
        assertThat(user.getUsername()).isNull();
        assertThat(user.hasPassword()).isFalse();
        // 한 번 쓴 확인으로 계정을 또 만들 수 없다
        signup(nickname()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("SOCIAL_001"));

        visit("/oauth2/authorization/google", sub)
                .andExpect(redirectedUrl("/login.html?social=done&by=google"))
                .andExpect(cookie().exists(RefreshTokenCookie.NAME));
    }

    @Test
    @DisplayName("로그인 상태와 제공자의 토큰은 세션에 남지 않는다")
    void nothingStaysInSession() throws Exception {
        linked(fixtures.user(Role.USER));

        visit("/oauth2/authorization/google", sub).andExpect(redirectedUrl("/login.html?social=done&by=google"));

        assertThat(Collections.list(session.getAttributeNames())).isEmpty();
        mockMvc.perform(get("/api/me/social").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("고유 번호는 대소문자를 구분한다 — 글자만 같은 다른 사람의 계정으로 들어가지 않는다")
    void providerUserIdIsCaseSensitive() throws Exception {
        linked(fixtures.user(Role.USER));

        visit("/oauth2/authorization/google", sub.toUpperCase()).andExpect(redirectedUrl("/social-signup.html"));
    }

    @Test
    @DisplayName("닉네임이 겹치거나 운영진으로 보이면 가입되지 않고, 고쳐서 다시 보낼 수 있다")
    void nicknameRulesApply() throws Exception {
        String taken = fixtures.user(Role.USER).getNickname();
        visit("/oauth2/authorization/google", sub);

        signup(taken).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("DISCUSSION_004"));
        signup("관리자1").andExpect(jsonPath("$.error.code").value("DISCUSSION_010"));
        signup(nickname()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("취소하면 로그인 화면으로, 위조 방지 값이 다르면 실패로 돌려보낸다")
    void cancelAndForgedState() throws Exception {
        String state = start("/oauth2/authorization/google").getFirst("state");
        mockMvc.perform(get("/login/oauth2/code/google").session(session)
                        .param("state", state).param("error", "access_denied"))
                .andExpect(redirectedUrl("/login.html?social=cancelled&by=google"));

        String nonce = start("/oauth2/authorization/google").getFirst("nonce");
        mockMvc.perform(get("/login/oauth2/code/google").session(session)
                        .param("state", "forged").param("code", practice.issueCode(sub, nonce)))
                .andExpect(redirectedUrl("/login.html?social=failed&by=google"));
        assertThat(socialAccountRepository.findByProviderAndProviderUserId(SocialProvider.GOOGLE, sub)).isEmpty();
    }

    @Test
    @DisplayName("연결은 지금 비밀번호를 묻고, 연결한 뒤에는 그 계정으로 로그인된다")
    void linkRequiresPassword() throws Exception {
        User user = fixtures.user(Role.USER);

        startLink(user, "wrong").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_002"))
                .andExpect(jsonPath("$.error.message").value("비밀번호가 올바르지 않아요."));
        startLink(user, null).andExpect(status().isUnauthorized());

        visit(urlOf(startLink(user, TestFixtures.PASSWORD)), sub)
                .andExpect(redirectedUrl("/mypage.html?social=linked&by=google#account"));
        assertThat(linkedUserId()).isEqualTo(user.getId());
        mockMvc.perform(as(user, get("/api/me/social")))
                .andExpect(jsonPath("$.data.username").value(user.getUsername()))
                .andExpect(jsonPath("$.data.hasPassword").value(true))
                .andExpect(jsonPath("$.data.linked[0]").value("GOOGLE"));
    }

    @Test
    @DisplayName("다른 회원에 연결된 소셜 계정은 가져올 수 없다")
    void cannotLinkSomeoneElsesAccount() throws Exception {
        User owner = fixtures.user(Role.USER);
        linked(owner);

        visit(urlOf(startLink(fixtures.user(Role.USER), TestFixtures.PASSWORD)), sub)
                .andExpect(redirectedUrl("/mypage.html?social=taken&by=google#account"));
        assertThat(linkedUserId()).isEqualTo(owner.getId());
    }

    @Test
    @DisplayName("주소만으로는 연결이 시작되지 않고, 연결하다 만 기록이 다음 로그인에 섞이지 않는다")
    void linkIntentCannotBeForgedOrLeak() throws Exception {
        visit("/oauth2/authorization/google?for=LINK", sub).andExpect(redirectedUrl("/social-signup.html"));

        startLink(fixtures.user(Role.USER), TestFixtures.PASSWORD);   // 시작만 하고 떠난다
        visit("/oauth2/authorization/google", sub).andExpect(redirectedUrl("/social-signup.html"));
        assertThat(socialAccountRepository.findByProviderAndProviderUserId(SocialProvider.GOOGLE, sub)).isEmpty();
    }

    @Test
    @DisplayName("비밀번호가 있으면 연결을 끊고, 로그인 방법이 그것뿐이면 끊지 못한다")
    void unlinkKeepsOneWayIn() throws Exception {
        User withPassword = fixtures.user(Role.USER);
        linked(withPassword);
        mockMvc.perform(as(withPassword, delete("/api/me/social/google"))).andExpect(status().isOk());
        assertThat(socialAccountRepository.findByUserIdOrderById(withPassword.getId())).isEmpty();
        assertThat(events.stream(SocialDisconnected.class))
                .containsExactly(new SocialDisconnected(SocialProvider.GOOGLE, sub));

        User socialOnly = socialOnly();
        mockMvc.perform(as(socialOnly, delete("/api/me/social/google"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SOCIAL_003"));
    }

    @Test
    @DisplayName("비밀번호가 없는 회원은 소셜 계정으로 본인을 확인해야 탈퇴된다")
    void socialOnlyWithdrawsAfterConfirming() throws Exception {
        User user = socialOnly();
        withdraw(user).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("SOCIAL_004"));

        visit(urlOf(startConfirm(user)), "somebody-else").andExpect(redirectedUrl("/mypage.html?social=mismatch&by=google#leave"));
        withdraw(user).andExpect(status().isBadRequest());

        visit(urlOf(startConfirm(user)), sub).andExpect(redirectedUrl("/mypage.html?social=confirmed&by=google#leave"));
        mockMvc.perform(as(user, get("/api/me/social"))).andExpect(jsonPath("$.data.confirmed").value(true));
        withdraw(user).andExpect(status().isOk());
        assertThat(events.stream(SocialDisconnected.class))
                .containsExactly(new SocialDisconnected(SocialProvider.GOOGLE, sub));

        entityManager.flush();
        entityManager.clear();
        assertThat(userRepository.findById(user.getId())).isEmpty();
        assertThat(socialAccountRepository.findByProviderAndProviderUserId(SocialProvider.GOOGLE, sub)).isEmpty();
    }

    @Test
    @DisplayName("세션 번호는 제공자에서 돌아올 때만 바뀐다 — 요청마다 바뀌면 동시에 나간 요청이 본인 확인 기록을 잃는다")
    void sessionIdChangesOnlyOnReturn() throws Exception {
        User user = socialOnly();
        String url = urlOf(startConfirm(user));
        String before = session.getId();
        visit(url, sub).andExpect(redirectedUrl("/mypage.html?social=confirmed&by=google#leave"));
        String after = session.getId();
        assertThat(after).isNotEqualTo(before);

        mockMvc.perform(as(user, get("/api/me/social"))).andExpect(jsonPath("$.data.confirmed").value(true));
        assertThat(session.getId()).isEqualTo(after);
    }

    @Test
    @DisplayName("로그인하지 않은 요청을 거절할 때 세션을 만들지 않는다")
    void rejectedRequestCreatesNoSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/me/social")).andExpect(status().isUnauthorized()).andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    @DisplayName("비밀번호가 있는 회원의 탈퇴는 소셜 확인으로 대신할 수 없다")
    void confirmationDoesNotReplacePassword() throws Exception {
        User user = fixtures.user(Role.USER);
        linked(user);
        visit(urlOf(startConfirm(user)), sub).andExpect(redirectedUrl("/mypage.html?social=confirmed&by=google#leave"));

        withdraw(user).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("AUTH_002"));
    }

    @Test
    @DisplayName("카카오로도 가입하고 로그인한다. 번호가 같아도 구글 회원과 섞이지 않는다")
    void kakaoSignsUpSeparately() throws Exception {
        linked(fixtures.user(Role.USER));   // 같은 번호의 구글 회원

        visit("/oauth2/authorization/kakao", sub).andExpect(redirectedUrl("/social-signup.html"));
        signup(nickname()).andExpect(status().isCreated());

        visit("/oauth2/authorization/kakao", sub).andExpect(redirectedUrl("/login.html?social=done&by=kakao"));
        assertThat(socialAccountRepository.findByProviderAndProviderUserId(SocialProvider.KAKAO, sub).orElseThrow()
                .getUserId()).isNotEqualTo(linkedUserId());
    }

    @Test
    @DisplayName("구글로만 가입한 회원은 구글로 확인한 뒤 이어서 카카오를 연결하고, 그러면 구글을 끊을 수 있다")
    void socialOnlyLinksSecondProvider() throws Exception {
        User user = socialOnly();

        String next = visit(urlOf(startLink(user, "kakao", null)), sub).andReturn().getResponse().getRedirectedUrl();
        assertThat(next).startsWith("/oauth2/authorization/kakao");
        visit(next, "kakao-" + sub).andExpect(redirectedUrl("/mypage.html?social=linked&by=kakao#account"));

        mockMvc.perform(as(user, delete("/api/me/social/google"))).andExpect(status().isOk());
        mockMvc.perform(as(user, get("/api/me/social"))).andExpect(jsonPath("$.data.linked.length()").value(1))
                .andExpect(jsonPath("$.data.linked[0]").value("KAKAO"));
    }

    @Test
    @DisplayName("확인한 사람이 그 회원이 아니면 다른 제공자로 이어 연결하지 않는다")
    void strangerCannotChainLink() throws Exception {
        User user = socialOnly();

        visit(urlOf(startLink(user, "kakao", null)), "somebody-else")
                .andExpect(redirectedUrl("/mypage.html?social=mismatch&by=google#account"));
        assertThat(socialAccountRepository.findByUserIdOrderById(user.getId())).hasSize(1);
    }

    /* ── 다녀오기 ── */

    /** 제공자로 떠난다. 제공자 주소에 실린 값들을 돌려준다. */
    private MultiValueMap<String, String> start(String url) throws Exception {
        MvcResult result = mockMvc.perform(get(url).session(session))
                .andExpect(status().is3xxRedirection()).andReturn();
        MultiValueMap<String, String> params = UriComponentsBuilder
                .fromUriString(result.getResponse().getRedirectedUrl()).build().getQueryParams();
        MultiValueMap<String, String> decoded = new org.springframework.util.LinkedMultiValueMap<>();
        params.forEach((k, v) -> decoded.add(k, URLDecoder.decode(v.getFirst(), StandardCharsets.UTF_8)));
        return decoded;
    }

    /** 떠났다가 그 사람으로 로그인하고 돌아온다. */
    private ResultActions visit(String url, String providerUserId) throws Exception {
        MultiValueMap<String, String> params = start(url);
        // 브라우저처럼 세션 쿠키를 싣는다. Spring 7의 가짜 요청은 이게 없으면 세션을 새것으로 보고, Security가 세션 번호를 바꾸지 않는다
        return mockMvc.perform(get(URI.create(params.getFirst("redirect_uri")).getPath()).session(session)
                .with(request -> { request.setRequestedSessionId(session.getId()); return request; })
                .param("state", params.getFirst("state"))
                .param("code", practice.issueCode(providerUserId, params.getFirst("nonce"))));
    }

    private ResultActions signup(String nickname) throws Exception {
        return mockMvc.perform(post("/api/auth/social/signup").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("nickname", nickname, "agreed", true))));
    }

    private ResultActions startLink(User user, String password) throws Exception {
        return startLink(user, "google", password);
    }

    private ResultActions startLink(User user, String provider, String password) throws Exception {
        return mockMvc.perform(as(user, post("/api/me/social/" + provider + "/link"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Collections.singletonMap("currentPassword", password))));
    }

    private ResultActions startConfirm(User user) throws Exception {
        return mockMvc.perform(as(user, post("/api/me/social/google/confirm")));
    }

    private ResultActions withdraw(User user) throws Exception {
        return mockMvc.perform(as(user, delete("/api/me")).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private String urlOf(ResultActions actions) throws Exception {
        String body = actions.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/url").asText();
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.session(session)
                .header("Authorization", "Bearer " + jwtTokenProvider.createToken(user.getId(), user.getRole()));
    }

    /* ── 재료 ── */

    private void linked(User user) {
        socialAccountRepository.saveAndFlush(
                SocialAccount.of(user.getId(), SocialProvider.GOOGLE, sub, LocalDateTime.now()));
    }

    private User socialOnly() {
        User user = User.builder().build();
        user.changeNickname(nickname());
        userRepository.saveAndFlush(user);
        linked(user);
        return user;
    }

    private Long linkedUserId() {
        return socialAccountRepository.findByProviderAndProviderUserId(SocialProvider.GOOGLE, sub)
                .orElseThrow().getUserId();
    }

    private static String nickname() {
        return "소셜" + UUID.randomUUID().toString().substring(0, 8);
    }
}
