package project.study.study_project.auth.social;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.stereotype.Component;
import project.study.study_project.user.domain.SocialProvider;

import java.util.List;

/**
 * 키를 넣어 둔 소셜 로그인 제공자들(docs/34). 키가 없으면 비어 있고, 그때는 소셜 로그인이 통째로 꺼진다.
 *
 * <p>{@code spring.security.oauth2.client.*}에 적지 않는 이유: 그쪽은 키가 비어 있으면 앱이 뜨지 않는다.
 * 저장소를 새로 받은 사람과 CI는 키 없이 떠야 한다.
 */
@Component
public class SocialClients {

    private final List<ClientRegistration> registrations;

    @Autowired
    public SocialClients(@Value("${social.google.client-id:}") String googleId,
                         @Value("${social.google.client-secret:}") String googleSecret) {
        // openid만 요청한다. 기본값(openid, profile, email)을 두면 쓰지도 않을 이름과 이메일을 받는다.
        this(googleId.isBlank() ? List.of() : List.of(
                CommonOAuth2Provider.GOOGLE.getBuilder(SocialProvider.GOOGLE.id())
                        .clientId(googleId).clientSecret(googleSecret).scope("openid").build()));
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
}
