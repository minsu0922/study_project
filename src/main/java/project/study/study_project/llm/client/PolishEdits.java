package project.study.study_project.llm.client;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * 교정 교열 응답 스키마(SR #431). 문서 전체를 다시 받으면 출력 요금이 교정 교열 비용의 85%였다.
 * 고친 곳만 받아 {@link ClaudeDocumentPolisher#apply}가 원고에 끼워 넣는다.
 */
@JsonClassDescription("교정 교열로 고친 곳 목록")
public record PolishEdits(
        @JsonPropertyDescription("고친 곳. 원고 순서대로. 고칠 곳이 없으면 빈 목록")
        List<Edit> edits
) {

    public record Edit(
            @JsonPropertyDescription("원고에서 고칠 부분을 한 글자도 바꾸지 않고 옮긴 글. 원고에 한 번만 나와야 한다")
            String before,
            @JsonPropertyDescription("before 자리에 넣을 고친 글. 지우면 빈 글")
            String after
    ) {
    }
}
