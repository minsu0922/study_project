package project.study.study_project.quiz.dto;

import java.util.List;

/**
 * 방금 낸 정답으로 역에 불이 켜졌다는 소식(설계 2026-12-01-station-light). 채점 응답에 실린다.
 *
 * @param light         HALF(편 하나를 마침) 또는 FULL(공개된 편을 다 마침)
 * @param clearedEdition 방금 마친 편. CONCEPT, BEGINNER, ADVANCED
 * @param lineLit       노선의 켜진 역 수
 * @param lineTotal     노선의 켤 수 있는 역 수. 문제가 없는 역은 세지 않는다
 * @param litCount      지금까지 켠 역 수
 * @param level         StationLevel 이름
 * @param nextLevelAt   다음 레벨에 필요한 역 수. 마지막 레벨이면 null
 * @param lineCleared   이번에 노선을 다 켰는가
 * @param scarf         다 켠 노선의 색 번호, 켠 순서
 * @param next          같은 노선에서 아직 안 켜진 다음 역. 없으면 null
 */
public record StationArrival(
        String light,
        Long stationId, String stationName,
        String lineCode, String lineLabel, int colorNo,
        String clearedEdition,
        int lineLit, int lineTotal,
        long litCount, String level, boolean levelUp, Integer nextLevelAt,
        boolean lineCleared, List<Integer> scarf,
        NextStation next
) {

    /** @param slug 읽을 문서. 아직 안 마친 편 가운데 개념편·입문편·심화편 순으로 앞선 편이다 */
    public record NextStation(Long id, String name, String slug) {
    }
}
