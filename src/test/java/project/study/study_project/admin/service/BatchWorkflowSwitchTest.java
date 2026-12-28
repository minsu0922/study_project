package project.study.study_project.admin.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import project.study.study_project.admin.service.BatchWorkflowSwitch.Batch;
import project.study.study_project.global.exception.BusinessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 배치 스위치 — GitHub에 워크플로 상태를 묻고 켜고 끈다. 토큰이 없으면 묻지 않는다. */
class BatchWorkflowSwitchTest {

    private static final String WORKFLOW = BatchWorkflowSwitch.API + "/repos/o/r/actions/workflows/llm-daily.yml";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer github = MockRestServiceServer.bindTo(builder).build();

    private BatchWorkflowSwitch withToken(boolean dailyFlag) {
        return new BatchWorkflowSwitch("tok", "o/r", dailyFlag, builder);
    }

    @Test
    @DisplayName("워크플로가 꺼져 있으면 yml 스위치가 켜져 있어도 일일 배치는 꺼짐이고, 두 번째는 기억한 값을 쓴다")
    void disabledWorkflowMeansOff() {
        github.expect(requestTo(WORKFLOW)).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer tok"))
                .andRespond(withSuccess("{\"state\":\"disabled_manually\"}", MediaType.APPLICATION_JSON));

        BatchWorkflowSwitch s = withToken(true);
        assertThat(s.dailyEnabled()).isFalse();
        assertThat(s.active(Batch.DAILY)).isFalse();   // 가짜 서버는 한 번만 답한다
        github.verify();
    }

    @Test
    @DisplayName("켜면 enable을 부르고, 그 뒤 상태는 GitHub에 다시 묻지 않고 켜짐이다")
    void enableCallsGitHub() {
        github.expect(requestTo(WORKFLOW + "/enable")).andExpect(method(HttpMethod.PUT))
                .andRespond(withNoContent());

        BatchWorkflowSwitch s = withToken(true);
        s.set(Batch.DAILY, true);

        assertThat(s.dailyEnabled()).isTrue();
        github.verify();
    }

    @Test
    @DisplayName("GitHub가 실패하면 켜기는 BATCH_002, 상태는 모름(null)이고 켜짐 표시는 yml을 따른다")
    void gitHubFailure() {
        github.expect(requestTo(WORKFLOW + "/disable")).andRespond(withServerError());
        github.expect(requestTo(WORKFLOW)).andRespond(withServerError());

        BatchWorkflowSwitch s = withToken(false);
        assertThatThrownBy(() -> s.set(Batch.DAILY, false)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("GitHub");
        assertThat(s.active(Batch.DAILY)).isNull();
        assertThat(s.dailyEnabled()).isFalse();
        github.verify();
    }

    @Test
    @DisplayName("토큰이 없으면 GitHub에 묻지 않고, 켜기는 BATCH_001로 막는다")
    void noToken() {
        BatchWorkflowSwitch s = new BatchWorkflowSwitch("", "o/r", true, builder);

        assertThat(s.active(Batch.CODE)).isNull();
        assertThat(s.dailyEnabled()).isTrue();
        assertThatThrownBy(() -> s.set(Batch.CODE, true)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("GITHUB_ACTIONS_TOKEN");
        github.verify();   // 예상하지 않은 요청이 오면 여기서 실패한다
    }
}
