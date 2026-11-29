package project.study.study_project.map.dto;

import project.study.study_project.map.domain.TopicLinkSource;
import project.study.study_project.map.domain.TopicLinkStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 관리자 「노선도」 화면의 환승 목록.
 *
 * @param uncheckedTopics 환승 후보를 아직 확인하지 않은 주제 수(켜진 분야만)
 * @param batchSize       후보 찾기 한 번에 물어보는 주제 수
 * @param maxPerTopic     주제 하나의 승인 상한
 */
public record TopicLinkListResponse(long uncheckedTopics, int batchSize, int maxPerTopic,
                                    long candidates, long approved, long rejected, List<Item> links) {

    public record Item(Long id, TopicLinkStatus status, TopicLinkSource source, String reason,
                       LocalDateTime decidedAt, Station a, Station b) {
    }

    /** @param approvedCount 이 주제가 쓰고 있는 승인 환승 수 */
    public record Station(Long id, String name, String topic, String domain, String domainLabel, int approvedCount) {
    }
}
