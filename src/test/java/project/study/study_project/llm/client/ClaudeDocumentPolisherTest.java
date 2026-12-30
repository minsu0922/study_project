package project.study.study_project.llm.client;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.llm.client.ClaudeCalls.BatchState;
import project.study.study_project.llm.client.ClaudeCalls.Raw;
import project.study.study_project.llm.support.PolishPreservation;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 문서 교정 교열 호출기 — 실제 API 대신 가짜 전송기로 요청 모양과 응답 처리를 본다. */
class ClaudeDocumentPolisherTest {

    private static final String BODY = "# 이름 풀이\n\n## 무엇인가\n\n리졸버는 대신 묻는 서버다.\n";

    @AfterEach
    void reset() {
        ClaudeCalls.resetForTest();
    }

    /** 바로 호출만 쓰는 가짜. 받은 요청을 남긴다. */
    static final class Fake implements ClaudeCalls.Transport {
        final List<MessageCreateParams> sent = new ArrayList<>();
        Raw reply;

        Fake(Raw reply) {
            this.reply = reply;
        }

        @Override
        public Raw send(MessageCreateParams params) {
            sent.add(params);
            return reply;
        }

        @Override
        public String submit(MessageCreateParams params) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BatchState poll(String batchId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Raw result(String batchId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void cancel(String batchId) {
        }
    }

    private static Raw reply(String before, String after, boolean truncated) {
        String json = "{\"edits\":[{\"before\":" + tools.jackson.databind.node.StringNode.valueOf(before)
                + ",\"after\":" + tools.jackson.databind.node.StringNode.valueOf(after) + "}]}";
        return new Raw(json, 1000, 500, 0, false, "", truncated);
    }

    private static Raw rawJson(String json) {
        return new Raw(json, 1000, 500, 0, false, "", false);
    }

    private static Fake install(Raw raw) {
        Fake fake = new Fake(raw);
        ClaudeCalls.useTransport(fake, ms -> { });
        return fake;
    }

    @Test
    @DisplayName("요청은 64,000토큰이고 사고를 켜지 않으며 교정 교열 프롬프트를 싣는다")
    void requestShape() {
        Fake fake = install(reply("대신 묻는", "대신 물어 주는", false));

        new ClaudeDocumentPolisher("claude-opus-5-5").polish("이름 풀이", BODY, DocumentEdition.BEGINNER);

        MessageCreateParams sent = fake.sent.get(0);
        assertThat(sent.maxTokens()).isEqualTo(64_000L);
        assertThat(sent.thinking()).isEmpty();
        assertThat(sent.system().orElseThrow().toString()).contains("내용은 그대로, 문장만 고친다");
    }

    @Test
    @DisplayName("사용자 메시지에 제목과 본문 전문을 싣는다")
    void userMessageCarriesTitleAndBody() {
        Fake fake = install(reply("대신 묻는", "대신 물어 주는", false));

        new ClaudeDocumentPolisher("claude-opus-5-5").polish("이름 풀이", BODY, DocumentEdition.BEGINNER);

        String user = fake.sent.get(0).messages().get(0).content().toString();
        assertThat(user).contains("이름 풀이").contains("리졸버는 대신 묻는 서버다.");
    }

    @Test
    @DisplayName("고친 곳을 원고에 끼워 넣은 본문을 돌려준다")
    void returnsPolishedBody() {
        install(reply("대신 묻는", "대신 물어 주는", false));

        assertThat(new ClaudeDocumentPolisher("claude-opus-5-5").polish("이름 풀이", BODY, DocumentEdition.BEGINNER))
                .isEqualTo("# 이름 풀이\n\n## 무엇인가\n\n리졸버는 대신 물어 주는 서버다.\n");
    }

    @Test
    @DisplayName("원고에 없거나 두 번 나오는 before는 그 수정만 버리고 나머지는 넣는다")
    void unplaceableEditsAreSkipped() {
        String body = "# 제목\n\n가는 가다. 가는 가다.\n\n나는 나다.\n";
        List<PolishEdits.Edit> edits = List.of(
                new PolishEdits.Edit("가는 가다.", "X"),          // 두 번 나온다
                new PolishEdits.Edit("없는 문장.", "Y"),          // 원고에 없다
                new PolishEdits.Edit("", "Z"),                    // 빈 before
                new PolishEdits.Edit("나는 나다.", "나는 나다!"));

        assertThat(ClaudeDocumentPolisher.apply(body, edits, DocumentEdition.BEGINNER))
                .isEqualTo("# 제목\n\n가는 가다. 가는 가다.\n\n나는 나다!\n");
    }

    @Test
    @DisplayName("빈 목록이면 원고 그대로, 목록이 없으면 실패로 던진다")
    void emptyListKeepsOriginalAndMissingListThrows() {
        install(rawJson("{\"edits\":[]}"));
        assertThat(new ClaudeDocumentPolisher("claude-opus-5-5").polish("이름 풀이", BODY, DocumentEdition.BEGINNER))
                .isEqualTo(BODY);

        install(rawJson("{}"));
        assertThatThrownBy(() -> new ClaudeDocumentPolisher("claude-opus-5-5")
                .polish("이름 풀이", BODY, DocumentEdition.BEGINNER))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("MAX_TOKENS에서 잘린 응답은 실패로 던진다 — 뒷부분이 빠진 문서가 나가면 안 된다")
    void truncatedReplyThrows() {
        install(reply("대신 묻는", "대신 물어 주는", true));

        assertThatThrownBy(() -> new ClaudeDocumentPolisher("claude-opus-5-5")
                .polish("이름 풀이", BODY, DocumentEdition.BEGINNER))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("MAX_TOKENS");
    }

    @Test
    @DisplayName("API 오류와 네트워크 오류는 배치가 원고를 쓰도록 한 가지 예외로 바꿔 던진다")
    void apiFailuresBecomeBusinessException() {
        AnthropicServiceException apiError = mock(AnthropicServiceException.class);
        when(apiError.statusCode()).thenReturn(400);
        when(apiError.getMessage()).thenReturn("bad request");

        for (RuntimeException failure : List.of(apiError, new AnthropicIoException("connection reset"))) {
            Fake failing = mock(Fake.class);
            when(failing.send(any())).thenThrow(failure);
            ClaudeCalls.useTransport(failing, ms -> { });

            assertThatThrownBy(() -> new ClaudeDocumentPolisher("claude-opus-5-5")
                    .polish("이름 풀이", BODY, DocumentEdition.BEGINNER))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LLM_003));
        }
    }

    @Test
    @DisplayName("비용 요약에 어느 편의 교정 교열인지 남긴다")
    void ledgerLabelNamesEdition() {
        install(reply("대신 묻는", "대신 물어 주는", false));

        new ClaudeDocumentPolisher("claude-opus-5-5").polish("이름 풀이", BODY, DocumentEdition.ADVANCED);

        assertThat(ClaudeCalls.ledger()).singleElement()
                .satisfies(u -> assertThat(u.label()).isEqualTo("문서 교정 교열(" + DocumentEdition.ADVANCED.getDisplayName() + ")"));
    }

    @Test
    @DisplayName("교정 교열 프롬프트가 여섯 원칙과 건드리지 않을 목록을 싣는다")
    void promptCarriesTheSixPrinciples() {
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT)
                .contains("내용은 그대로, 문장만 고친다")
                .as("단어 목록으로 적으면 그 단어만 잡는다. 예시는 기준을 보여 주는 용도다")
                .contains("예시에 없는 표현도 같은 기준으로 고친다")
                .contains("1. 전환 공식을 없앤다").contains("2. 되풀이되는 틀을 푼다").contains("3. 어휘와 문법을 바로잡는다")
                .contains("4. 길이를 정보량에 맞춘다").contains("5. 문장 부호와 비유 표시를 정돈한다").contains("6. 보수적으로 고친다")
                .as("말끝만 바꾸면 틀이 남았다(시스템 콜 심화편 비교)").contains("말끝만 바꾸면 틀이 남는다")
                .as("용어를 바꿔 쓰면 독자가 다른 것으로 읽는다").contains("같은 대상을 부르는 말은 되풀이해도 그대로 둔다")
                .as("내용 보태기는 사실 검수의 일이다").contains("원고에 없던 조건, 예외, 설명을 보태지 않는다")
                .as("다리 문장이 지워지면 정의 줄이 꼬리표 목록에 붙는다").contains("용어 정의 목록 바로 앞의 안내 문장")
                .as("알림말이 없으면 비유가 실제 장면처럼 읽힌다").contains("비유 문장은 비유임이 드러나야 한다")
                .as("심화편 정리는 면접 대본이라 따옴표를 남긴다").contains("면접에서 말할 대사다")
                .as("한 문장짜리 문단이 늘었다(2026-11-18)").contains("원고에 없던 한 문장 문단을 새로 만들지 않는다")
                .as("고친 문장이 \"~보자\"로 끝났다(2026-11-19)").contains("청유형·명령형으로 바꾸지 않는다")
                .as("소제목과 상자가 하나만 바뀌어도 편 전체를 버린다")
                .contains("소제목이 어색해도 고치지 않는다").contains("이것도 하나만 바뀌면 글 전체를 버린다")
                .as("앞뒤에 말을 붙이면 보존 대조에서 원본으로 돌아간다").contains("고친 곳만 목록으로 내놓는다").contains("변경 사유를 붙이지 않는다");
    }

    /** 코드가 되돌리는 말을 프롬프트가 알려 주지 않으면, 고친 덩어리가 이유 없이 버려진다. */
    @Test
    @DisplayName("코드가 대조하는 조건어와 줄 머리가 프롬프트에 모두 적혀 있다")
    void promptListsEverythingTheCodeChecks() {
        assertThat(ClaudeDocumentPolisher.SYSTEM_PROMPT)
                .contains(PolishPreservation.CONDITION_WORDS)
                .contains("실제와 다른 점:", "준비물:", "예시 값이다.");
    }
}
