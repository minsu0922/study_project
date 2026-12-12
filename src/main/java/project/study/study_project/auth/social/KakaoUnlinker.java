package project.study.study_project.auth.social;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.service.SocialDisconnected;

/**
 * 탈퇴하거나 연결을 끊은 회원을 카카오 쪽에서도 끊는다. 카카오가 탈퇴 절차에 반드시 넣으라고 정한 일이다(docs/34).
 *
 * <p>DB에 확정된 뒤에 부르고, 실패해도 탈퇴를 되돌리지 않는다.
 * shortcut: 다시 시도하지 않고 로그만 남긴다. 실패가 쌓이면 표에 적어 두고 재시도한다.
 */
@Slf4j
@Component
class KakaoUnlinker {

    static final String URL = "https://kapi.kakao.com/v1/user/unlink";

    private final String adminKey;
    private final RestClient restClient;

    KakaoUnlinker(@Value("${social.kakao.admin-key:}") String adminKey, RestClient.Builder builder) {
        this.adminKey = adminKey;
        this.restClient = builder.build();
    }

    @TransactionalEventListener
    void on(SocialDisconnected event) {
        if (event.provider() != SocialProvider.KAKAO) {
            return;
        }
        if (adminKey.isBlank()) {
            log.warn("카카오 어드민 키가 없어 연결을 해제하지 못했다: 회원번호={}", event.providerUserId());
            return;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("target_id_type", "user_id");
        form.add("target_id", event.providerUserId());
        try {
            restClient.post().uri(URL)
                    .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + adminKey)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("카카오 연결 해제 실패: 회원번호={} 이유={}", event.providerUserId(), e.getMessage());
        }
    }
}
