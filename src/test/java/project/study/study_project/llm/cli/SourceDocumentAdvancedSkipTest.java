package project.study.study_project.llm.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import project.study.study_project.TestDomains;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.support.JsonMappers;
import project.study.study_project.llm.support.TopicQueue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 심화편을 뺀 주제의 고급 문제일은 입문편으로 폴백하지 않고 건너뛴다(SR #401). */
class SourceDocumentAdvancedSkipTest {

    private static final String DATE = "2027-01-09";

    @TempDir
    Path dir;

    private void writeTopics(String skipAdvanced) throws Exception {
        Files.writeString(dir.resolve(TopicQueue.FILE_NAME), """
                { "topics": [ { "id": 7, "domain": "NETWORK", "topic": "주제", "beginnerTopicBox": "입문"%s } ] }
                """.formatted(skipAdvanced));
    }

    private void writeDocument(GeneratedDocumentItem advanced) throws Exception {
        GeneratedDocumentFile file = new GeneratedDocumentFile("테스트", DATE, DATE + "T00:00:00Z", TestDomains.NETWORK,
                "test-model", new GeneratedDocumentItem("제목", "slug", "# 입문편\n", List.of("net")), advanced)
                .withTopicId(7L);
        Path docDir = Files.createDirectories(dir.resolve(BatchOptions.DOCUMENT_SUBDIR));
        JsonMappers.STRICT.writeValue(docDir.resolve(DATE + ".json").toFile(), file);
    }

    @Test
    @DisplayName("심화편을 끈 주제이고 심화편이 없으면 건너뛴다")
    void skipsWhenTopicDropsAdvanced() throws Exception {
        writeTopics(", \"skipAdvanced\": true");
        writeDocument(null);

        assertThat(SourceDocumentFinder.advancedSkipped(dir, DATE)).isTrue();
    }

    @Test
    @DisplayName("심화편을 켠 주제는 심화편 생성이 실패했어도 지금처럼 폴백한다")
    void keepsFallbackWhenTopicKeepsAdvanced() throws Exception {
        writeTopics("");
        writeDocument(null);

        assertThat(SourceDocumentFinder.advancedSkipped(dir, DATE)).isFalse();
    }

    @Test
    @DisplayName("끄기 전에 만든 심화편이 있으면 그 심화편으로 낸다")
    void usesExistingAdvancedEvenIfDroppedLater() throws Exception {
        writeTopics(", \"skipAdvanced\": true");
        writeDocument(new GeneratedDocumentItem("제목", "slug-advanced", "# 심화편\n", List.of("net")));

        assertThat(SourceDocumentFinder.advancedSkipped(dir, DATE)).isFalse();
    }
}
