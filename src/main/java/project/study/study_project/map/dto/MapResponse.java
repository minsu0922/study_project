package project.study.study_project.map.dto;

import java.util.List;

/**
 * 기술 지도 — 분야가 노선, 주제가 역이고, 역마다 문서와 내 진도가 붙는다.
 *
 * @param links 승인한 환승. 주제 번호 두 개씩이고, 두 주제가 모두 domains 안에 있다
 */
public record MapResponse(List<DomainNode> domains, List<List<Long>> links) {

    /** @param colorNo 노선 색 번호(CSS 변수 --line-N) */
    public record DomainNode(String code, String label, int colorNo, List<TopicNode> topics) {
    }

    /**
     * @param title       문서 제목(없으면 줄인 주제 문장)
     * @param shortName   역 이름
     * @param description 주제 문장의 줄표 뒤 설명. 없으면 null
     */
    public record TopicNode(Long id, String title, String shortName, String description, List<DocLink> documents,
                            long problemTotal, long attempted, long solved) {
    }

    /** @param edition "BEGINNER" 또는 "ADVANCED" */
    public record DocLink(String slug, String title, String edition) {
    }
}
