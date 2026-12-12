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
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 구글·카카오를 흉내 내는 연습용 서버(docs/34 「로컬에서 해 보기」). 키가 없는 로컬에서 버튼을 눌러 보고,
 * 테스트에서는 다녀오는 길 전체(state·nonce·서명 확인 포함)를 시험한다.
 *
 * <p>개발 프로필에서만 뜬다. 실수로 운영에서 켜져도 남의 계정으로는 못 들어간다.
 * 자기 PC에서만 열리고, 내주는 사람이 연습 계정 둘뿐이다.
 */
@Component
@Profile("dev")
class PracticeProvider {

    private static final String CLIENT_ID = "practice";

    private record Visit(String providerUserId, String nonce) {
    }

    private final Map<String, Visit> codes = new ConcurrentHashMap<>();
    private final HttpServer server;
    private final RSAKey key;
    private final String base;

    PracticeProvider() throws IOException, JOSEException {
        key = new RSAKeyGenerator(2048).keyID(CLIENT_ID).generate();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        base = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/jwks", ex -> send(ex, "application/json", new JWKSet(key.toPublicJWK()).toString()));
        server.createContext("/token", this::token);
        server.createContext("/auth", this::chooser);
        server.start();
    }

    /** 진짜 등록 정보에서 가는 곳만 이 서버로 바꾼다. */
    ClientRegistration imitate(ClientRegistration real) {
        return ClientRegistration.withClientRegistration(real)
                .clientId(CLIENT_ID).clientSecret(UUID.randomUUID().toString()).issuerUri(base)
                .authorizationUri(base + "/auth/" + real.getRegistrationId())
                .tokenUri(base + "/token").jwkSetUri(base + "/jwks").build();
    }

    /** 그 사람이 확인을 마쳤을 때 제공자가 돌려주는 일회용 코드. */
    String issueCode(String providerUserId, String nonce) {
        String code = UUID.randomUUID().toString();
        codes.put(code, new Visit(providerUserId, nonce));
        return code;
    }

    @PreDestroy
    void stop() {
        server.stop(0);
    }

    private void token(HttpExchange ex) throws IOException {
        String form = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String code = UriComponentsBuilder.newInstance().query(form).build().getQueryParams().getFirst("code");
        Visit visit = code == null ? null : codes.remove(code);
        if (visit == null) {
            ex.sendResponseHeaders(400, -1);
            ex.close();
            return;
        }
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(base).audience(CLIENT_ID).subject(visit.providerUserId())
                        .claim("nonce", visit.nonce())
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300))).build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IOException(e);
        }
        send(ex, "application/json", """
                {"access_token":"unused","token_type":"bearer","expires_in":300,"scope":"openid","id_token":"%s"}
                """.formatted(jwt.serialize()));
    }

    private void chooser(HttpExchange ex) throws IOException {
        var query = UriComponentsBuilder.fromUri(ex.getRequestURI()).build().getQueryParams();
        String back = URLDecoder.decode(query.getFirst("redirect_uri"), StandardCharsets.UTF_8)
                + "?state=" + query.getFirst("state");
        String nonce = URLDecoder.decode(query.getFirst("nonce"), StandardCharsets.UTF_8);
        String name = ex.getRequestURI().getPath().endsWith("kakao") ? "카카오" : "Google";
        send(ex, "text/html; charset=utf-8", """
                <!DOCTYPE html><html lang="ko"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1"><title>연습용 {name} 확인</title>
                <style>body{max-width:360px;margin:48px auto;padding:0 16px;font-family:sans-serif;line-height:1.6}
                a{display:block;margin:10px 0;padding:12px 16px;border:1px solid #747775;border-radius:8px;color:#1f1f1f}</style>
                </head><body><h1>연습용 {name} 확인</h1>
                <p>진짜 {name} 화면이 아니에요. 키를 넣지 않은 로컬에서 흐름만 해 보는 화면이에요.</p>
                <a id="one" href="{back}&amp;code={one}">연습 계정 1로 계속</a>
                <a id="two" href="{back}&amp;code={two}">연습 계정 2로 계속</a>
                <a id="cancel" href="{back}&amp;error=access_denied">취소</a></body></html>
                """.replace("{name}", name).replace("{back}", HtmlUtils.htmlEscape(back))
                .replace("{one}", issueCode("practice-1", nonce)).replace("{two}", issueCode("practice-2", nonce)));
    }

    private static void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(200, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }
}
