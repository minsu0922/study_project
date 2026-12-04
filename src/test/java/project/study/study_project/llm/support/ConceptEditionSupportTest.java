package project.study.study_project.llm.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.document.support.DocumentEditions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 개념편(설계 2026-12-03)의 메모·대기열·slug·재료 꺼내기. API는 부르지 않는다. */
class ConceptEditionSupportTest {

    @TempDir
    Path dir;

    @Test
    void 개념편_전용_칸이_있으면_공통_칸_대신_싣는다() {
        TopicBrief brief = TopicBrief.parse("""
                핵심 개념: TCP 연결, SYN, ACK
                개념편 핵심 개념: TCP 연결
                다루지 않을 것: 연결 종료 4단계
                개념편 다루지 않을 것: 세 신호의 이름과 값
                그림: 3-way handshake 순서도
                개념편 그림: 무전기 교신 장면
                직접 확인: netstat로 ESTABLISHED 보기
                """);

        String concept = brief.forConcept();

        assertThat(concept).contains("핵심 개념: TCP 연결\n").doesNotContain("SYN")
                .contains("다루지 않을 것: 세 신호의 이름과 값")
                .contains("그림: 무전기 교신 장면")
                .contains("직접 확인: netstat로 ESTABLISHED 보기")
                .doesNotContain("연결 종료 4단계").doesNotContain("3-way handshake 순서도");
        assertThat(brief.forBeginner()).as("입문편은 개념편 칸을 받지 않는다")
                .contains("다루지 않을 것: 연결 종료 4단계").contains("핵심 개념: TCP 연결, SYN, ACK").doesNotContain("무전기").doesNotContain("직접 확인");
    }

    @Test
    void 개념편_전용_칸이_없으면_공통_칸을_쓴다() {
        TopicBrief brief = TopicBrief.parse("핵심 개념: 서브넷\n다루지 않을 것: CIDR 계산\n그림: 주소 나누기");

        assertThat(brief.forConcept()).contains("다루지 않을 것: CIDR 계산").contains("그림: 주소 나누기");
    }

    @Test
    void 개념편_글의_주제는_선택이다() {
        TopicBrief brief = TopicBrief.withTopicBoxes(TopicBrief.parse("핵심 개념: 서브넷"), "입문", "심화");

        assertThat(brief.hasConceptTopicBox()).isFalse();
        assertThat(TopicBrief.withConceptTopicBox(brief, "  ")).isSameAs(brief);
        TopicBrief withConcept = TopicBrief.withConceptTopicBox(brief, "개념 글");
        assertThat(withConcept.hasConceptTopicBox()).isTrue();
        assertThat(withConcept.beginnerTopicBox()).isEqualTo("입문");
        assertThat(TopicBrief.withTopicBoxes(withConcept, "입문2", "심화2").conceptTopicBox())
                .as("입문·심화 상자를 다시 얹어도 개념편 상자는 남는다").isEqualTo("개념 글");
    }

    @Test
    void 개념편_상자가_없어도_배치가_주제를_건너뛰지_않는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), """
                { "topics": [
                  { "id": 1, "domain": "NETWORK", "topic": "패킷", "beginnerTopicBox": "입", "advancedTopicBox": "심" },
                  { "id": 2, "domain": "OS", "topic": "프로세스", "beginnerTopicBox": "입", "advancedTopicBox": "심" },
                  { "id": 3, "domain": "NETWORK", "topic": "TCP 연결", "beginnerTopicBox": "입", "advancedTopicBox": "심",
                    "conceptTopicBox": "개념 글", "lastUsedAt": "2026-01-01" }
                ] }
                """);

        TopicQueue queue = TopicQueue.read(dir);

        assertThat(queue.boxlessCount()).isZero();
        TopicQueue.Picked first = queue.next();
        assertThat(first.topic()).isEqualTo("패킷");
        assertThat(first.conceptTopicBox()).isNull();
    }

    @Test
    void 역_번호는_같은_분야_안에서_대기열_순서로_센다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), """
                { "topics": [
                  { "id": 1, "domain": "NETWORK", "topic": "패킷", "beginnerTopicBox": "입", "advancedTopicBox": "심", "lastUsedAt": "2026-01-01" },
                  { "id": 2, "domain": "OS", "topic": "프로세스", "beginnerTopicBox": "입", "advancedTopicBox": "심", "lastUsedAt": "2026-01-01" },
                  { "id": 3, "domain": "NETWORK", "topic": "TCP 연결", "beginnerTopicBox": "입", "advancedTopicBox": "심",
                    "conceptTopicBox": "개념 글" }
                ] }
                """);

        TopicQueue queue = TopicQueue.read(dir);
        TopicQueue.Picked picked = queue.next();

        assertThat(picked.topic()).isEqualTo("TCP 연결");
        assertThat(picked.conceptTopicBox()).isEqualTo("개념 글");
        assertThat(queue.stationNumberOf(picked)).isEqualTo(2);
        assertThat(queue.stationsInDomain(picked)).extracting(TopicQueue.Station::number, TopicQueue.Station::id)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, 1L), org.assertj.core.groups.Tuple.tuple(2, 3L));
    }

    @Test
    void 개념편_slug의_짝은_입문편이다() {
        assertThat(DocumentEditions.isConcept("tcp-handshake-concept")).isTrue();
        assertThat(DocumentEditions.isAdvanced("tcp-handshake-concept")).isFalse();
        assertThat(DocumentEditions.counterpartSlugOf("tcp-handshake-concept")).isEqualTo("tcp-handshake");
        assertThat(DocumentEditions.counterpartSlugOf("tcp-handshake")).as("입문편의 짝은 그대로 심화편")
                .isEqualTo("tcp-handshake-advanced");
        assertThat(DocumentEditions.labelOf("tcp-handshake-concept")).isEqualTo("개념편");
        assertThat(DocumentEditions.baseSlugOf("tcp-handshake-advanced")).isEqualTo("tcp-handshake");
        assertThat(DocumentEditions.baseSlugOf("-concept")).as("꼬리만 남는 값은 짝으로 쓰지 않는다")
                .isEqualTo("-concept");
        assertThat(DocumentEditions.conceptSlugOf("tcp-handshake")).isEqualTo("tcp-handshake-concept");
    }

    @Test
    void 앞서_만든_개념편에서_용어_비유_화면을_꺼낸다() {
        String body = """
                # TCP 연결

                ## 개념 정의 — 무전기로 하는 첫 교신

                무전기로 처음 교신할 때는 용건부터 말하지 않는다.

                ```mermaid
                flowchart LR
                  %% 손그림: 장면. 무전기를 든 두 사람이 세 번 말을 주고받는다
                  A["손그림 자리: 무전기 교신"]
                ```

                - **연결(connection, 이어진 상태)** — 데이터를 주고받기 전에 맞춰 둔 상태다.
                - **3-way handshake(세 번 인사)** — 신호 세 개를 주고받는 절차다.

                ## 직접 확인 — 지금 맺어진 연결 보기

                1. 윈도우는 cmd를 열고 `netstat -an`을 입력한다.
                2. 맥은 터미널을 연다.
                """;

        ConceptMaterials.Material m = ConceptMaterials.of(6, "TCP 연결", body);

        assertThat(m.terms()).containsExactly("연결(connection, 이어진 상태)", "3-way handshake(세 번 인사)");
        assertThat(m.metaphor()).isEqualTo("장면. 무전기를 든 두 사람이 세 번 말을 주고받는다");
        assertThat(m.screen()).isEqualTo("윈도우는 cmd를 열고 `netstat -an`을 입력한다.");
    }

    @Test
    void 손으로_해_보기는_준비물_줄을_화면으로_꺼낸다() {
        String body = "## 직접 확인 — 찾아보기로 재 보기\n\n준비물: 뒤에 찾아보기가 있는 두꺼운 책 한 권\n\n1. 책을 편다.\n";

        assertThat(ConceptMaterials.of(3, "인덱스", body).screen())
                .isEqualTo("준비물: 뒤에 찾아보기가 있는 두꺼운 책 한 권");
        assertThat(ConceptMaterials.of(3, "인덱스", "본문만").terms()).isEqualTo(List.of());
    }
}
