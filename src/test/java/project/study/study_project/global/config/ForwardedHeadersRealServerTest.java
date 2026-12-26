package project.study.study_project.global.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 프록시 뒤에서 접속 정보를 바로 아는가(docs/35). 헤더를 처리하는 것이 톰캣이라 MockMvc로는 볼 수 없다.
 * MySQL과 Redis가 필요하다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"social.google.client-id=test", "social.google.client-secret=test"})
class ForwardedHeadersRealServerTest {

    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient(); // 리다이렉트를 따라가지 않는다

    @Test
    @DisplayName("프록시가 https로 받았으면 소셜 로그인이 https 주소로 돌아오고 쿠키에 Secure가 붙는다")
    void httpsBehindProxy() throws Exception {
        HttpResponse<Void> response = client.send(request("/oauth2/authorization/google")
                .header("X-Forwarded-Proto", "https").build(), HttpResponse.BodyHandlers.discarding());

        assertThat(response.headers().firstValue("Location").orElseThrow())
                .contains("redirect_uri=https://localhost/login/oauth2/code/google");
        assertThat(response.headers().firstValue("Set-Cookie").orElseThrow()).contains("Secure");
        assertThat(response.headers().firstValue("Strict-Transport-Security")).isPresent();
    }

    @Test
    @DisplayName("로그인 한도는 프록시가 본 이용자 IP마다 따로 세고, 이용자가 적어 보낸 왼쪽 값은 쓰지 않는다")
    void rateLimitCountsClientIp() throws Exception {
        String attacker = randomIp();
        for (int i = 0; i < 5; i++) {
            assertThat(login(attacker)).isNotEqualTo(429);
        }

        assertThat(login(randomIp() + ", " + attacker)).isEqualTo(429);
        assertThat(login(randomIp())).isNotEqualTo(429);
    }

    private int login(String forwardedFor) throws Exception {
        return client.send(request("/api/auth/login")
                .header("X-Forwarded-For", forwardedFor).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"nobody\",\"password\":\"wrong-pass1\"}"))
                .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    /** 앞 실행이 Redis에 남긴 한도와 겹치지 않게 매번 고른다. 198.18.0.0/15는 시험용 대역이다. */
    private static String randomIp() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "198.18." + random.nextInt(256) + "." + random.nextInt(1, 255);
    }
}
