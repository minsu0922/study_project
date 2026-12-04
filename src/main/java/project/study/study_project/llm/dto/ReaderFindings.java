package project.study.study_project.llm.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import project.study.study_project.llm.client.DocumentEdition;
import project.study.study_project.llm.client.ReaderFinding;

import java.util.List;

/**
 * 배치 파일의 독자 점검 칸. 사실 검수와 달리 편마다 따로 읽으므로 섞지 않고 편별로 둔다.
 *
 * @param beginner 입문편 지적. 그 편 점검을 못 돌렸으면 {@code null}
 * @param advanced 심화편 지적. 심화편이 없거나 점검을 못 돌렸으면 {@code null}
 * @param concept  개념편 지적. 없으면 쓰지 않는다 — 이 칸을 모르는 옛 앱이 엄격한 읽기로 흡수에 실패하지 않게
 */
public record ReaderFindings(List<ReaderFinding> beginner, List<ReaderFinding> advanced,
                             @JsonInclude(JsonInclude.Include.NON_NULL) List<ReaderFinding> concept) {

    public ReaderFindings(List<ReaderFinding> beginner, List<ReaderFinding> advanced) {
        this(beginner, advanced, null);
    }

    public List<ReaderFinding> of(DocumentEdition edition) {
        return switch (edition) {
            case CONCEPT -> concept;
            case BEGINNER -> beginner;
            case ADVANCED -> advanced;
        };
    }
}
