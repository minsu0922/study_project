package project.study.study_project.llm.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.llm.domain.ImportedDraftFile;

import static org.assertj.core.api.Assertions.assertThat;

/** 들여온 파일 기록 칸이 긴 개념편 경로를 담는지 — 100자일 때 102자 경로가 롤백됐다(SR #77) */
@SpringBootTest
@Transactional
class ImportedDraftFileLengthTest {

    @Autowired
    ImportedDraftFileRepository repository;

    @Test
    void 백자가_넘는_개념편_경로도_기록한다() {
        String key = "documents/concept/2026-12-08-spring-layered-architecture-controller-service-repository-dto-entity.json";

        repository.saveAndFlush(ImportedDraftFile.of(key, 1));

        assertThat(repository.existsById(key)).isTrue();
    }
}
