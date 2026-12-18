package project.study.study_project.llm.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.TestDomains;
import project.study.study_project.llm.client.DocumentEdition;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.FileFormats;
import project.study.study_project.llm.support.JsonMappers;
import project.study.study_project.llm.support.TopicQueue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 한 편만 다시 만들기(SR #204)의 기준 파일 고르기와 멈추는 자리. API는 부르지 않는다. */
class DocumentBatchEditionOnlyTest {

    @TempDir
    Path dir;

    private static final String QUEUE = """
            { "topics": [
              { "id": 7, "domain": "NETWORK", "topic": "TCP 연결", "beginnerTopicBox": "입", "advancedTopicBox": "심" },
              { "id": 8, "domain": "NETWORK", "topic": "HTTP", "beginnerTopicBox": "입" }
            ] }
            """;

    private static GeneratedDocumentItem doc(String slug) {
        return new GeneratedDocumentItem("제목", slug, "# 제목\n", List.of());
    }

    private void write(Path docDir, String name, long topicId, GeneratedDocumentItem advanced) throws Exception {
        Files.createDirectories(docDir);
        GeneratedDocumentFile file = DocumentBatch.documentFile(LocalDate.parse(name.substring(0, 10)), TestDomains.NETWORK, "m",
                doc("tcp"), advanced, null).withTopicId(topicId);
        Files.writeString(docDir.resolve(name), FileFormats.toJson(JsonMappers.STRICT, FileFormats.Kind.DOCUMENTS, file));
    }

    @Test
    void 기준_파일은_주제_번호가_같은_가장_최근_파일이다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        write(dir, "2026-12-01.json", 7, doc("tcp-advanced"));
        write(dir, "2026-12-18-tcp-advanced.json", 7, doc("tcp-advanced"));
        write(dir, "2026-12-20.json", 8, doc("http-advanced"));

        GeneratedDocumentFile base = DocumentBatch.baseFile(dir, TopicQueue.read(dir).byId(7));

        assertThat(base.date()).as("이름순으로 뒤 파일이 이긴다").isEqualTo("2026-12-18");
        assertThat(base.topicId()).isEqualTo(7L);
        assertThat(DocumentBatch.baseFile(dir, TopicQueue.read(dir).byId(8)).document().slug()).isEqualTo("tcp");
    }

    @Test
    void 주제_번호_글의_주제_기준_파일_중_하나라도_없으면_아무것도_만들지_않는다() throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), QUEUE);
        Path docDir = dir.resolve("documents");
        write(docDir, "2026-12-01.json", 8, null);

        // 번호 없음 · 대기열에 없음 · 심화편 상자 없음(8번) · 기준 파일 없음(7번)
        for (String id : List.of("", "99", "8", "7")) {
            DocumentBatch.generateEditionOnly(Map.of("out", dir.toString(), "topic-id", id, "date", "2026-12-18"),
                    "m", null, false, false, DocumentEdition.ADVANCED);
        }

        try (var files = Files.list(docDir)) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("2026-12-01.json");
        }
    }
}
