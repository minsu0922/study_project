package project.study.study_project.llm.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.TestDomains;
import project.study.study_project.llm.client.ClaudeDocumentGenerator;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.FileFormats;
import project.study.study_project.llm.support.JsonMappers;
import project.study.study_project.llm.support.TopicQueue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 개념편 요청 재료를 문서 파일에서 모으는지(설계 2026-12-03 6.2). API는 부르지 않는다. */
class DocumentBatchConceptTest {

    @TempDir
    Path dir;

    private void writeDoc(String date, long topicId, GeneratedDocumentItem concept) throws Exception {
        GeneratedDocumentItem beginner = new GeneratedDocumentItem("입문", "b" + topicId, "# 입문\n", List.of());
        GeneratedDocumentFile file = DocumentBatch.documentFile(LocalDate.parse(date), TestDomains.NETWORK, "m",
                beginner, null, null).withTopicId(topicId).withConceptDocument(concept);
        Files.writeString(dir.resolve(date + ".json"), FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, file));
    }

    private static GeneratedDocumentItem concept(String title, String term) {
        return new GeneratedDocumentItem(title, "x-concept",
                "# " + title + "\n\n## 개념 정의 — 비유\n\n- **" + term + "** — 뜻이다.\n", List.of());
    }

    @Test
    void 같은_노선_앞뒤_역의_개념편을_나눠_싣는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), """
                { "topics": [
                  { "id": 1, "domain": "NETWORK", "topic": "패킷", "beginnerTopicBox": "입", "advancedTopicBox": "심", "lastUsedAt": "2026-01-01" },
                  { "id": 2, "domain": "NETWORK", "topic": "TCP 연결", "beginnerTopicBox": "입", "advancedTopicBox": "심", "conceptTopicBox": "개념" },
                  { "id": 3, "domain": "NETWORK", "topic": "HTTP", "beginnerTopicBox": "입", "advancedTopicBox": "심", "lastUsedAt": "2026-01-02" }
                ] }
                """);
        writeDoc("2026-11-01", 1, concept("옛 패킷", "옛 용어"));
        writeDoc("2026-11-05", 1, concept("패킷 교환", "패킷"));
        writeDoc("2026-11-09", 3, concept("HTTP 메시지", "헤더"));
        writeDoc("2026-11-10", 3, null); // 개념편 없는 날은 재료가 아니다

        TopicQueue queue = TopicQueue.read(dir);
        ClaudeDocumentGenerator.ConceptRequest req = DocumentBatch.conceptRequest(dir, queue, queue.next());

        assertThat(req.earlier()).singleElement().satisfies(m -> {
            assertThat(m.station()).isEqualTo(1);
            assertThat(m.title()).as("같은 역은 가장 최근 개념편").isEqualTo("패킷 교환");
            assertThat(m.terms()).containsExactly("패킷");
        });
        assertThat(req.others()).extracting(m -> m.station()).containsExactly(1, 3);
    }

    private static final String QUEUE = """
            { "topics": [
              { "id": 7, "domain": "NETWORK", "topic": "TCP 연결", "memo": "핵심 개념: TCP 연결",
                "beginnerTopicBox": "입", "advancedTopicBox": "심", "conceptTopicBox": "개념", "lastUsedAt": "2026-11-02" },
              { "id": 8, "domain": "NETWORK", "topic": "HTTP", "beginnerTopicBox": "입", "advancedTopicBox": "심" }
            ] }
            """;

    private void writeBeginner(String date, Long topicId, String slug, project.study.study_project.global.common.DomainCode domain)
            throws Exception {
        GeneratedDocumentItem beginner = new GeneratedDocumentItem("제목 " + slug, slug, "# 제목\n", List.of());
        GeneratedDocumentFile file = DocumentBatch.documentFile(LocalDate.parse(date), domain, "m", beginner, null, null)
                .withTopicId(topicId);
        Files.writeString(dir.resolve(date + ".json"), FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, file));
    }

    @Test
    void 아이디로_줄을_꺼내고_사용일을_읽는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        TopicQueue queue = TopicQueue.read(dir);

        TopicQueue.Picked picked = queue.byId(7);
        assertThat(picked.topic()).isEqualTo("TCP 연결");
        assertThat(picked.conceptTopicBox()).isEqualTo("개념");
        assertThat(queue.lastUsedAtOf(picked)).isEqualTo("2026-11-02");
        assertThat(queue.lastUsedAtOf(queue.byId(8))).isNull();
        assertThat(queue.byId(99)).isNull();
    }

    @Test
    void 나간_입문편은_주제_번호가_먼저고_없으면_사용일_파일이다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        TopicQueue queue = TopicQueue.read(dir);
        TopicQueue.Picked picked = queue.byId(7);

        writeBeginner("2026-11-02", null, "by-date", TestDomains.NETWORK);
        assertThat(DocumentBatch.baseDocument(dir, picked, "2026-11-02").slug())
                .as("번호를 적기 전 파일은 사용일로 찾는다").isEqualTo("by-date");

        writeBeginner("2026-11-20", 7L, "by-id", TestDomains.NETWORK);
        assertThat(DocumentBatch.baseDocument(dir, picked, "2026-11-02").slug()).isEqualTo("by-id");
    }

    @Test
    void 사용일_파일의_분야가_다르면_쓰지_않는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        TopicQueue.Picked picked = TopicQueue.read(dir).byId(7);
        writeBeginner("2026-11-02", null, "other", TestDomains.OS);

        assertThat(DocumentBatch.baseDocument(dir, picked, "2026-11-02")).isNull();
        assertThat(DocumentBatch.baseDocument(dir, picked, null)).isNull();
    }

    @Test
    void 개념편만_만든_파일도_다음_개념편의_재료가_된다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        TopicQueue queue = TopicQueue.read(dir);
        Path conceptDir = Files.createDirectories(dir.resolve(DocumentBatch.CONCEPT_SUBDIR));
        GeneratedDocumentFile only = DocumentBatch.conceptOnlyFile(LocalDate.parse("2026-12-04"), TestDomains.NETWORK,
                "m", concept("TCP 연결 수립", "연결"), 7L);
        String json = FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, only);
        Files.writeString(conceptDir.resolve("2026-12-04-tcp.json"), json);

        GeneratedDocumentFile back = FileFormats.read(JsonMappers.STRICT, conceptDir.resolve("2026-12-04-tcp.json"),
                FileFormats.Kind.DOCUMENTS, GeneratedDocumentFile.class);
        assertThat(back.document()).isNull();
        assertThat(back.conceptDocument().title()).isEqualTo("TCP 연결 수립");

        var req = DocumentBatch.conceptRequest(dir, queue, queue.byId(8));
        assertThat(req.earlier()).singleElement().satisfies(m -> assertThat(m.terms()).containsExactly("연결"));
    }

    @Test
    void 주제_번호나_개념편_상자가_없으면_아무것도_만들지_않는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        writeBeginner("2026-11-20", 8L, "http", TestDomains.NETWORK);

        for (String id : List.of("", "abc", "99", "8")) {
            DocumentBatch.generateConceptOnly(java.util.Map.of("out", dir.toString(), "topic-id", id,
                    "date", "2026-12-04"), "m", null, false, false);
        }

        assertThat(dir.resolve("documents").resolve(DocumentBatch.CONCEPT_SUBDIR)).doesNotExist();
    }

    @Test
    void 문서_폴더가_없으면_빈_재료다() {
        TopicQueue queue = TopicQueue.read(dir);

        assertThat(DocumentBatch.conceptRequest(dir.resolve("none"), queue,
                new TopicQueue.Picked(0, TestDomains.NETWORK, "t"))).isSameAs(ClaudeDocumentGenerator.ConceptRequest.EMPTY);
    }
}
