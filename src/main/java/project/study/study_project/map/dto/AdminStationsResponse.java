package project.study.study_project.map.dto;

import java.util.List;

/**
 * 관리 콘솔 「역 공사」(설계 2026-12-02-station-admin-code-line).
 *
 * @param building         공사 중인 역. 다음 단계가 가까운 역이 먼저, 같으면 기다리는 사람이 많은 역이 먼저다
 * @param noProblem        열렸지만 문제가 없어 불을 켤 수 없는 분야 역
 * @param unusedCodeTopics 아직 안 쓴 코드 주제 수. 0이면 배치가 쓴 주제를 다시 써서 새 코드 역이 생기지 않는다
 */
public record AdminStationsResponse(List<Item> building, List<Item> noProblem, long unusedCodeTopics) {

    /**
     * @param kind    CONCEPT(분야 노선) 또는 CODE(자바 코드 노선)
     * @param stage   끝낸 단계 수. 분야 역은 글의 주제·문서 초안·역 열림·문제 승인, 코드 역은 코드 주제·문제 생성·문제 검수·역 열림
     * @param next    TOPIC_BOX(글의 주제 쓰기), BATCH(배치가 만든다), REVIEW_DOCUMENT(문서 초안 검수), REVIEW_PROBLEM(문제 검수)
     * @param waiting 열리면 알림을 받기로 한 사람 수
     * @param pending 검수를 기다리는 초안 수
     */
    public record Item(Long id, String name, String topic, String lineCode, String lineLabel, int colorNo, String kind,
                       int stage, String next, long waiting, long pending) {
    }
}
