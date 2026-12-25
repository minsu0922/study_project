package project.study.study_project.llm.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import project.study.study_project.llm.client.DocumentEdition;

import java.util.List;

/**
 * 배치 파일의 교정 교열 결과 칸(2026-11-26). 검수함이 그 편이 교정 교열을 거쳤는지, 어디를 원고로 뒀는지 보여 준다.
 * 전에는 이 결과가 Actions 요약에만 남아, 검수할 때 원고 그대로 나간 편을 알아볼 수 없었다.
 *
 * @param beginner 입문편 결과
 * @param advanced 심화편 결과. 심화편이 없으면 {@code null}
 * @param concept  개념편 결과. 없으면 쓰지 않는다 — 이 칸을 모르는 옛 앱이 엄격한 읽기로 흡수에 실패하지 않게
 */
public record PolishResults(Edition beginner, Edition advanced,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Edition concept) {

    public PolishResults(Edition beginner, Edition advanced) {
        this(beginner, advanced, null);
    }

    public Edition of(DocumentEdition edition) {
        return switch (edition) {
            case CONCEPT -> concept;
            case BEGINNER -> beginner;
            case ADVANCED -> advanced;
        };
    }

    /**
     * @param applied 교정본을 한 덩어리라도 썼는지
     * @param reason  편 전체를 원고로 둔 이유. 썼으면 {@code null}
     * @param kept    교정본을 썼지만 원고로 둔 덩어리마다 사유와 자리. 없으면 빈 목록
     */
    public record Edition(boolean applied, String reason, List<String> kept) {
    }
}
