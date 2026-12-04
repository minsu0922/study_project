package project.study.study_project.llm.dto;

import jakarta.validation.constraints.Size;

/**
 * 한 주제의 「글의 주제」 상자 두 편을 통째로 바꾸는 요청(V48).
 *
 * <p>분야·주제를 고치는 PATCH와 따로 둔 이유: 그 요청에 칸을 더하면 상자를 안 보내는
 * 기존 호출이 상자를 지운다. 이 요청은 두 칸이 곧 전부라 비운 칸은 "안 씀"으로 저장한다.
 *
 * @param beginner 입문편 상자 본문. 인용 기호 없이 문단만 쓴다
 * @param advanced 심화편 상자 본문
 * @param concept  개념편 상자 본문(V59, 선택). {@code null}이면 지금 값을 그대로 둔다 —
 *                 개념편 칸이 없는 옛 화면이 저장할 때 지워지지 않게. 지우려면 빈 글을 보낸다
 */
public record AdminTopicBoxesRequest(
        @Size(max = 3000, message = "입문편 글의 주제는 3,000자를 넘을 수 없어요.")
        String beginner,

        @Size(max = 3000, message = "심화편 글의 주제는 3,000자를 넘을 수 없어요.")
        String advanced,

        @Size(max = 3000, message = "개념편 글의 주제는 3,000자를 넘을 수 없어요.")
        String concept
) {

    /** 개념편 칸이 없는 요청 — V59 전의 호출부와 테스트가 쓴다. */
    public AdminTopicBoxesRequest(String beginner, String advanced) {
        this(beginner, advanced, null);
    }
}
