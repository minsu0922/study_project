package project.study.study_project.auth.social;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.service.SocialDisconnected;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 카카오 연결 해제 — 어드민 키로 그 회원번호를 끊고, 실패해도 탈퇴를 막지 않는다. */
class KakaoUnlinkerTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer kakao = MockRestServiceServer.bindTo(builder).build();

    @Test
    @DisplayName("떨어진 카카오 회원번호를 어드민 키로 해제한다")
    void unlinksKakao() {
        kakao.expect(requestTo(KakaoUnlinker.URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "KakaoAK key"))
                .andExpect(content().formDataContains(Map.of("target_id_type", "user_id", "target_id", "123")))
                .andRespond(withSuccess());

        new KakaoUnlinker("key", builder).on(new SocialDisconnected(SocialProvider.KAKAO, "123"));

        kakao.verify();
    }

    @Test
    @DisplayName("카카오가 실패해도 예외를 밖으로 내지 않는다")
    void failureStaysInside() {
        kakao.expect(requestTo(KakaoUnlinker.URL)).andRespond(withServerError());

        assertThatCode(() -> new KakaoUnlinker("key", builder)
                .on(new SocialDisconnected(SocialProvider.KAKAO, "123"))).doesNotThrowAnyException();
        kakao.verify();
    }

    @Test
    @DisplayName("구글이거나 어드민 키가 없으면 부르지 않는다")
    void staysQuietOtherwise() {
        assertThatCode(() -> {
            new KakaoUnlinker("key", builder).on(new SocialDisconnected(SocialProvider.GOOGLE, "123"));
            new KakaoUnlinker("", builder).on(new SocialDisconnected(SocialProvider.KAKAO, "123"));
        }).doesNotThrowAnyException();   // 가짜 서버는 예상하지 않은 요청이 오면 실패시킨다
        kakao.verify();
    }
}
