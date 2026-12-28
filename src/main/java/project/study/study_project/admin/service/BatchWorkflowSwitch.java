package project.study.study_project.admin.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 배치 워크플로를 GitHub에서 켜고 끈다(SR #367). 배치는 GitHub Actions에서 돌아서 앱이 멈출 길이 이것뿐이다.
 *
 * <p>워크플로를 끄면 예약 실행도 수동 실행도 막힌다. 손으로 한 번 돌리려면 먼저 켠다.
 * 토큰이 없으면(테스트·토큰 안 넣은 운영) GitHub에 묻지 않고, 켜짐 표시는 yml 스위치만 본다.
 */
@Slf4j
@Component
public class BatchWorkflowSwitch {

    public enum Batch {
        DAILY("llm-daily.yml"), CODE("llm-code-problems.yml");

        final String workflowFile;

        Batch(String workflowFile) {
            this.workflowFile = workflowFile;
        }
    }

    static final String API = "https://api.github.com";
    /** 상단 띠가 화면을 옮길 때마다 부른다. 그때마다 GitHub에 묻지 않게 잠시 기억한다 */
    static final Duration TTL = Duration.ofSeconds(60);

    private final String token;
    private final boolean dailyFlag;
    private final RestClient restClient;
    private final Map<Batch, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(boolean active, Instant at) {
    }

    private record Workflow(String state) {
    }

    BatchWorkflowSwitch(@Value("${github.actions-token:}") String token,
                        @Value("${github.repo:minsu0922/study_project}") String repo,
                        @Value("${llm.generation.batch-enabled:true}") boolean dailyFlag,
                        RestClient.Builder builder) {
        this.token = token;
        this.dailyFlag = dailyFlag;
        // 저장소 이름의 / 가 %2F로 바뀌지 않게 uri 변수 말고 기본 주소에 넣는다
        this.restClient = builder.baseUrl(API + "/repos/" + repo + "/actions/workflows")
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .build();
    }

    public boolean available() {
        return !token.isBlank();
    }

    /** 워크플로가 켜져 있는지. 물을 수 없으면(토큰 없음·GitHub 실패) null */
    public Boolean active(Batch batch) {
        if (!available()) {
            return null;
        }
        Cached c = cache.get(batch);
        if (c != null && c.at().plus(TTL).isAfter(Instant.now())) {
            return c.active();
        }
        try {
            Workflow w = restClient.get().uri("/{file}", batch.workflowFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve().body(Workflow.class);
            boolean active = w != null && "active".equals(w.state());
            cache.put(batch, new Cached(active, Instant.now()));
            return active;
        } catch (RestClientException e) {
            log.warn("GitHub 워크플로 상태를 읽지 못했다: {} 이유={}", batch.workflowFile, e.getMessage());
            return null;
        }
    }

    public void set(Batch batch, boolean enabled) {
        if (!available()) {
            throw new BusinessException(ErrorCode.BATCH_001);
        }
        try {
            restClient.put().uri("/{file}/{action}",
                            batch.workflowFile, enabled ? "enable" : "disable")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("GitHub 워크플로 켜기·끄기 실패: {} 이유={}", batch.workflowFile, e.getMessage());
            throw new BusinessException(ErrorCode.BATCH_002);
        }
        cache.put(batch, new Cached(enabled, Instant.now()));
    }

    /** 일일 배치가 실제로 만드는가. yml 스위치(CLI가 보는 값)와 워크플로가 둘 다 켜져야 한다 */
    public boolean dailyEnabled() {
        return dailyFlag && !Boolean.FALSE.equals(active(Batch.DAILY));
    }
}
