package project.study.study_project.llm.dto;

import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.domain.TopicQueueItem;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 주제 범위 한 줄의 화면용 표현.
 *
 * <p>{@code domainLabel}(한글 이름)을 서버가 함께 내려보내는 것은 이 프로젝트의 기존 규칙이다
 * — 프런트가 상수명→한글 표를 따로 들고 있으면 분야를 하나 추가할 때 두 곳을 고쳐야 하고,
 * 언젠가 한쪽만 고쳐진다.
 *
 * @param usedCount 이 범위로 만든 문서 편수. 화면에서 <b>범위가 말라 가는 것</b>을 알아채는
 *                  유일한 신호라 목록에 반드시 띄운다
 * @param next      다음 문서일에 쓰일 범위인지. 판정 규칙(안 쓴 것 먼저 → 가장 오래된 것)이
 *                  화면과 배치 양쪽에 있으면 언젠가 어긋나므로, <b>서버가 계산해</b> 내려보낸다
 * @param order     <b>전체 목록에서 몇 번째인가</b>(1부터). 화면이 행 번호로 대신 쓰던 값인데,
 *                  검색·쪽 나누기가 붙으면서(2026-08-29) 그 방식이 무너졌다 — 3쪽의 첫 줄이
 *                  "1번"으로 보이고, 검색 결과의 두 번째 줄이 "2번"으로 보인다.
 *                  이 숫자의 뜻은 "화면의 몇째 줄"이 아니라 "내가 놓은 순서에서 몇 번째"다
 * @param position  <b>배치가 몇 번째로 꺼내나</b>(1부터, 1이 다음 차례). 화면에 보이는 숫자는 이것이다.
 *                  {@code order}를 보이면 쓴 주제가 뒤로 밀린 탓에 첫 줄이 "2", 끝 줄이 "1"로 보였다
 */
public record TopicQueueItemResponse(
        Long id,
        DomainCode domain,
        String domainLabel,
        String topic,
        String memo,
        int sortOrder,
        LocalDate lastUsedAt,
        int usedCount,
        boolean next,
        int order,
        int position,
        TopicKind kind,
        String beginnerTopicBox,
        String advancedTopicBox,
        boolean hasTopicBoxes,
        String conceptTopicBox,
        String shortName,
        LocalDateTime linkCheckedAt,
        boolean skipConcept,
        boolean skipAdvanced,
        Integer beginnerCodeExamples,
        boolean codeProblems
) {

    /**
     * @param domainLabel 화면 표기 이름. DTO의 정적 팩터리는 스프링 빈({@code DomainCatalog})에
     *                    닿을 수 없으므로 부르는 서비스가 미리 찾아 넘긴다(Task 4 규칙)
     */
    public static TopicQueueItemResponse from(TopicQueueItem item, String domainLabel, boolean next,
                                              int order, int position) {
        return new TopicQueueItemResponse(
                item.getId(), item.getDomain(), domainLabel,
                item.getTopic(), item.getMemo(), item.getSortOrder(),
                item.getLastUsedAt(), item.getUsedCount(), next, order, position, item.getKind(),
                item.getBeginnerTopicBox(), item.getAdvancedTopicBox(), item.hasTopicBoxes(),
                item.getConceptTopicBox(),
                item.getShortName(), item.getLinkCheckedAt(),
                item.isSkipConcept(), item.isSkipAdvanced(), item.getBeginnerCodeExamples(),
                item.isCodeProblems());
    }
}
