package project.study.study_project.llm.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 개념편 검증 규칙(설계 2026-12-03 6.3). */
class DocumentDraftValidatorConceptTest {

    private static final String FIG = "```mermaid\nflowchart LR\n  %% 손그림: 장면. 무전기를 든 두 사람\n  A[\"손그림 자리: 교신\"]\n```\n";

    /** 규칙을 다 지킨 개념편. 각 테스트가 한 곳만 바꾼다 */
    private static String concept() {
        return """
                # TCP 연결 수립

                > **글의 주제**
                >
                > 왜 바로 보내지 않고 인사부터 할까?

                ## 선행 개념 — 먼저 떠올릴 두 가지
                - **TCP** — 조각에 번호를 매기는 규칙이다(「패킷 교환 방식과 프로토콜 계층」).

                ## 개념 정의 — 무전기로 하는 첫 교신
                무전기로 처음 교신할 때는 용건부터 말하지 않는다.

                %s
                - **연결(connection, 이어진 상태)** — 데이터를 주고받기 전에 맞춰 둔 상태다.
                - **3-way handshake(세 번 인사)** — 신호 세 개를 주고받는 절차다.

                실제와 다른 점: 무전기는 목소리만 확인한다.

                ## 필요한 이유 — 인사 없이 보내면 생기는 일
                인사 없이 보내면 두 가지가 어긋난다.

                %s
                ## 동작 원리 — 세 번의 인사
                브라우저가 서버와 연결을 맺는 순서다.

                %s
                1. 브라우저가 연결을 청한다.
                2. 서버가 답한다.
                3. 브라우저가 확인한다.

                ## 역할과 한계 — 인사가 맡는 일
                인사가 맡는 일과 맡지 않는 일을 나눠 본다.

                | 구분 | 내용 |
                | --- | --- |
                | 하는 일 | 받을 준비를 확인한다 |
                | 하지 않는 일 | 데이터를 숨기지 않는다. HTTPS 몫이다 |

                > **TCP는 데이터를 보내기 전에 세 번 인사한다.**

                ## 직접 확인 — 지금 맺어진 연결 보기
                연결 상태를 눈으로 본다.

                1. 윈도우는 cmd에서 `netstat -an`을 입력한다.

                ```text
                TCP 192.168.0.10:51234 ① 203.0.113.10:443 ② ESTABLISHED ③
                ```
                예시 값이다. 실제로는 열어 둔 사이트 수만큼 줄이 나온다.

                ## 이해 점검 — 내 말로 설명해 보기
                스스로 설명해 본다.

                ### 1. 무전기로 설명해 보자

                > 답: 세 번 주고받는다.

                ## 이어지는 질문 — 입문편에서 풀 궁금증
                - 세 신호에는 어떤 값이 오갈까?

                입문편에서 이 질문을 다룬다.

                ## 참고 자료
                이 글의 동작은 아래 문서에서 확인할 수 있다.
                - [RFC 9293](https://www.rfc-editor.org/rfc/rfc9293) — 세 번의 인사
                """.formatted(FIG, FIG, FIG);
    }

    private static List<String> messages(String doc) {
        return DocumentDraftValidator.validate("TCP 연결 수립", "tcp-handshake-concept", doc).stream()
                .map(DraftCheck::message).toList();
    }

    @Test
    void 규칙을_지킨_개념편은_개념편_경고가_없다() {
        List<DraftCheck> checks = DocumentDraftValidator.validate("TCP 연결 수립", "tcp-handshake-concept", concept());

        // 견본은 손그림 요청을 품고 있어 그 차단(SR #206)만은 뜬다. 여기서는 편 규칙만 본다
        assertThat(checks).filteredOn(c -> !c.message().startsWith("손그림 요청이")).noneMatch(DraftCheck::isBlocking);
        assertThat(checks).extracting(DraftCheck::message).noneMatch(m -> m.contains("개념편"))
                .as("입문편 필수 절이나 심화편 규칙으로 판정하지 않는다").noneMatch(m -> m.contains("입문편에 필수 절"));
    }

    @Test
    void 필수_절이_빠지면_막는다() {
        String doc = concept().replace("## 직접 확인 — 지금 맺어진 연결 보기", "## 해 보기");

        assertThat(DocumentDraftValidator.validate("TCP 연결 수립", "tcp-handshake-concept", doc))
                .anyMatch(c -> c.isBlocking() && c.message().contains("개념편에 필수 절이 없습니다: ## 직접 확인"));
    }

    @Test
    void 그림_개수와_자리를_본다() {
        String doc = concept().replaceFirst("(?s)## 필요한 이유(.*?)```mermaid.*?```\n", "## 필요한 이유$1");

        assertThat(messages(doc)).anyMatch(m -> m.contains("그림이 2개입니다"))
                .anyMatch(m -> m.contains("그림이 꼭 있어야 할 절에 그림이 없습니다: ## 필요한 이유"));
    }

    @Test
    void 새_용어가_넷이면_알린다() {
        String doc = concept().replace("- **3-way handshake", "- **시작 번호** — 첫 번호다.\n- **SYN** — 신호다.\n- **3-way handshake");

        assertThat(messages(doc)).anyMatch(m -> m.contains("새 용어가 4개입니다"));
    }

    @Test
    void 결론_상자는_글의_주제_상자를_빼고_하나다() {
        String doc = concept().replace("## 직접 확인", "> **둘째 결론.**\n\n## 직접 확인");

        assertThat(messages(concept())).noneMatch(m -> m.contains("결론 상자"));
        assertThat(messages(doc)).anyMatch(m -> m.contains("결론 상자(> **문장**)가 2개입니다"));
    }

    @Test
    void 예시_값_줄과_금지_제목과_기호를_본다() {
        String doc = concept().replace("예시 값이다. 실제로는", "실제로는")
                .replace("## 이어지는 질문", "## 자주 하는 오해\n오해를 바로잡는다.\n\n## 이어지는 질문")
                .replace("하지 않는 일 |", "하지 않는 일 ✓ |")
                .replace("%% 손그림: 장면.", "%% 손그림: 비트 칸.");

        assertThat(messages(doc)).anyMatch(m -> m.contains("\"예시 값이다.\""))
                .anyMatch(m -> m.contains("입문편·심화편 절 제목이 있습니다: ## 자주 하는 오해"))
                .anyMatch(m -> m.contains("기호가 있습니다: ✓"))
                .anyMatch(m -> m.contains("「비트 칸」"));
    }
}
