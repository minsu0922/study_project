package project.study.study_project.auth.social;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/**
 * 구글 흉내를 내는 서버. 진짜 구글 없이 "다녀오는 길" 전체(state·nonce·서명 확인 포함)를 시험한다.
 * 계정 고르기 화면도 있어 브라우저로 눌러 볼 수 있다.
 */
class FakeProvider {

    private static final String CLIENT_ID = "test-client";

    private final HttpServer server;
    private final RSAKey key;
    private final String base;

    FakeProvider() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test").generate();
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException | JOSEException e) {
            throw new IllegalStateException(e);
        }
        base = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/jwks", ex -> send(ex, "application/json", new JWKSet(key.toPublicJWK()).toString()));
        server.createContext("/token", this::token);
        server.createContext("/auth", this::chooser);
        server.start();
    }

    SocialClients clients() {
        return new SocialClients(List.of(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(CLIENT_ID).clientSecret("secret").scope("openid")
                .issuerUri(base).authorizationUri(base + "/auth").tokenUri(base + "/token").jwkSetUri(base + "/jwks")
                .build()));
    }

    void stop() {
        server.stop(0);
    }

    /** 그 사람이 로그인했을 때 제공자가 돌려주는 일회용 코드. 뜻을 코드 자체에 담아 서버가 기억할 것을 없앤다. */
    static String codeFor(String sub, String nonce) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((sub + "|" + nonce).getBytes(StandardCharsets.UTF_8));
    }

    private void token(HttpExchange ex) throws IOException {
        String form = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String code = URLDecoder.decode(form.replaceAll("(?:.*&)?code=([^&]*).*", "$1"), StandardCharsets.UTF_8);
        String[] parts = new String(Base64.getUrlDecoder().decode(code), StandardCharsets.UTF_8).split("\\|");
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(),
                new JWTClaimsSet.Builder().issuer(base).audience(CLIENT_ID).subject(parts[0]).claim("nonce", parts[1])
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300))).build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IOException(e);
        }
        send(ex, "application/json", """
                {"access_token":"unused","token_type":"Bearer","expires_in":300,"scope":"openid","id_token":"%s"}
                """.formatted(jwt.serialize()));
    }

    private void chooser(HttpExchange ex) throws IOException {
        var query = UriComponentsBuilder.fromUri(ex.getRequestURI()).build().getQueryParams();
        String back = URLDecoder.decode(query.getFirst("redirect_uri"), StandardCharsets.UTF_8)
                + "?state=" + query.getFirst("state");
        String nonce = URLDecoder.decode(query.getFirst("nonce"), StandardCharsets.UTF_8);
        send(ex, "text/html; charset=utf-8", "<a id=a href='%s&code=%s'>A</a> <a id=b href='%s&code=%s'>B</a> <a id=no href='%s&error=access_denied'>취소</a>"
                .formatted(back, codeFor("person-A", nonce), back, codeFor("person-B", nonce), back));
    }

    private static void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(200, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }
}
