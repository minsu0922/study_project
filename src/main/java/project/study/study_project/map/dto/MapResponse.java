package project.study.study_project.map.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 기술 노선도 — 분야가 노선, 주제가 역이고, 역마다 문서와 내 진도가 붙는다.
 *
 * @param links 승인한 이어지는 주제 쌍. 두 주제가 모두 domains 안에 있다
 */
public record MapResponse(List<DomainNode> domains, List<LinkNode> links) {

    /** @param reason 두 주제가 함께 다루는 장치 한 줄. 없으면 null */
    public record LinkNode(Long a, Long b, String reason) {
    }

    /**
     * @param colorNo 노선 색 번호(CSS 변수 --line-N)
     * @param kind    CONCEPT(분야 노선) 또는 CODE(자바 코드 노선, code = JAVA_CODE). 코드 노선의 역은 문서가 없다
     */
    public record DomainNode(String code, String label, int colorNo, List<TopicNode> topics, String kind) {
    }

    /**
     * @param id          주제 번호. 주제 없이 나온 문서가 선 역은 문서 번호에 음수 부호를 붙인다
     * @param title       문서 제목(없으면 줄인 주제 문장)
     * @param shortName   역 이름
     * @param description 주제 문장의 줄표 뒤 설명. 없으면 null
     * @param light       NONE, HALF(마친 편이 있음), FULL(켜짐). 비로그인은 NONE
     * @param litAt       켜진 때. 기록이 아직 없으면 null
     * @param newProblems 켜진 역에서 아직 못 맞힌 문제 수. 그 밖에는 0
     * @param openedAt    역이 열린 때. 공사 중이거나 장부 전부터 열려 있던 역은 null
     * @param watching    공사 중 역에서 내가 알림을 신청했는가. 비로그인은 false
     */
    public record TopicNode(Long id, String title, String shortName, String description, List<DocLink> documents,
                            long problemTotal, long attempted, long solved,
                            String light, LocalDateTime litAt, long newProblems,
                            LocalDateTime openedAt, boolean watching) {
    }

    /** @param edition "CONCEPT", "BEGINNER", "ADVANCED". 순서는 문서 id 순이라 화면이 편 순서로 다시 세운다 */
    public record DocLink(String slug, String title, String edition, long problemTotal, long solved) {
    }
}
