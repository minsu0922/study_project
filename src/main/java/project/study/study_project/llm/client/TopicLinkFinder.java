package project.study.study_project.llm.client;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;
import java.util.Set;

/** 이어지는 주제 후보를 찾는 경계. 실제 구현은 Claude를 부르고, 테스트는 가짜를 넣는다. */
public interface TopicLinkFinder {

    /** @param concepts 대기열 메모의 「핵심 개념」. 지시 형식이 아닌 메모면 null */
    record Topic(Long id, String domain, String topic, String concepts, String outOfScope) {
    }

    /** 이미 정했거나 확인을 기다리는 쌍 — 다시 내지 않게 알려 준다. */
    record Pair(Long one, Long other) {
    }

    record Suggestion(
            @JsonPropertyDescription("[찾을 주제]에 있는 주제의 번호")
            Long topicId,

            @JsonPropertyDescription("topicId와 분야가 다른, [전체 주제]에 있는 주제의 번호")
            Long otherId,

            @JsonPropertyDescription("두 글이 함께 다루는 장치의 이름과, 각 글에서 그 장치가 맡는 일. 한국어 한 문장, 100자 이내")
            String reason
    ) {
    }

    record Result(
            @JsonPropertyDescription("환승 후보 목록. 없으면 빈 목록")
            List<Suggestion> suggestions
    ) {
    }

    List<Suggestion> find(List<Topic> topics, Set<Long> targetIds, List<Pair> decided, int maxPerTopic);
}
