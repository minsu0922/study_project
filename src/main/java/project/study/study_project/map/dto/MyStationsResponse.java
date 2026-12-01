package project.study.study_project.map.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 내가 켠 역 — 홈의 부우와 도장첩이 쓴다(설계 2026-12-01-subway-home).
 *
 * @param litCount    지금까지 켠 역 수. 지워진 문서의 역도 센다
 * @param level       StationLevel 이름
 * @param nextLevelAt 다음 레벨에 필요한 역 수. 마지막 레벨이면 null
 * @param scarf       다 켠 노선의 색 번호, 켠 순서
 * @param lastLine    가장 최근에 편을 마친 노선의 분야 코드. 없으면 null
 * @param stamps      지금 노선도에 있는 켠 역, 최근 것이 먼저
 */
public record MyStationsResponse(long litCount, String level, Integer nextLevelAt, List<Integer> scarf,
                                 String lastLine, List<Stamp> stamps) {

    public record Stamp(Long stationId, String stationName, String lineCode, String lineLabel, int colorNo,
                        LocalDateTime litAt) {
    }
}
