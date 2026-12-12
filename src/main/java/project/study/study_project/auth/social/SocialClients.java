package project.study.study_project.auth.social;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import project.study.study_project.user.domain.SocialProvider;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 지금 쓸 수 있는 소셜 로그인 제공자들(docs/34). 키가 없는 제공자는 빠진다. 개발 프로필에서는 연습용 서버가 대신한다.
 *
 * <p>{@code spring.security.oauth2.client.*}에 적지 않는 이유: 그쪽은 키가 비어 있으면 앱이 뜨지 않는다.
 * 저장소를 새로 받은 사람과 CI는 키 없이 떠야 한다.
 */
@Component
public class SocialClients {

    private final List<ClientRegistration> registrations;

    @Autowired
    SocialClients(Environment env, ObjectProvider<PracticeProvider> practice) {
        this(Arrays.stream(SocialProvider.values())
                .map(provider -> register(provider, env, practice.getIfAvailable()))
                .filter(Objects::nonNull).toList());
    }

    SocialClients(List<ClientRegistration> registrations) {
        this.registrations = registrations;
    }

    public boolean isEnabled() {
        return !registrations.isEmpty();
    }

    public List<SocialProvider> providers() {
        return registrations.stream().map(r -> SocialProvider.from(r.getRegistrationId())).toList();
    }

    public InMemoryClientRegistrationRepository repository() {
        return new InMemoryClientRegistrationRepository(registrations);
    }

    private static ClientRegistration register(SocialProvider provider, Environment env, PracticeProvider practice) {
        String id = env.getProperty("social." + provider.id() + ".client-id", "");
        String secret = env.getProperty("social." + provider.id() + ".client-secret", "");
        if (!id.isBlank()) {
            return template(provider).clientId(id).clientSecret(secret).build();
        }
        return practice == null ? null : practice.imitate(template(provider).clientId("none").build());
    }

    /** openid만 요청한다. 쓰지도 않을 이름과 이메일을 받지 않는다. */
    static ClientRegistration.Builder template(SocialProvider provider) {
        return switch (provider) {
            case GOOGLE -> CommonOAuth2Provider.GOOGLE.getBuilder(provider.id()).scope("openid");
            case KAKAO -> ClientRegistration.withRegistrationId(provider.id())
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)   // 카카오는 이 방식만 받는다
                    .redirectUri("{baseUrl}/{action}/oauth2/code/{registrationId}")
                    .scope("openid")
                    .issuerUri("https://kauth.kakao.com")
                    .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                    .tokenUri("https://kauth.kakao.com/oauth/token")
                    .jwkSetUri("https://kauth.kakao.com/.well-known/jwks.json")
                    .userNameAttributeName("sub");
        };
    }
}
