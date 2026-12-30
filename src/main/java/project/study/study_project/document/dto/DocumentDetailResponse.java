package project.study.study_project.document.dto;

import project.study.study_project.document.domain.Document;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.tag.domain.Tag;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 문서 단건 응답(본문 포함) — API 스펙(docs/03).
 *
 * @param edition         "입문편"/"심화편". <b>짝이 실제로 있을 때만</b> 채운다(2026-09-03).
 *                        짝이 없는 한 편짜리 문서에 편 이름을 달면 읽는 사람이 없는 글을 찾아 나선다.
 * @param counterpartSlug 짝이 되는 편의 slug. 없으면 {@code null} — 화면은 이 값으로
 *                        배지와 링크를 함께 켜고 끈다(둘이 따로 놀면 링크만 남는 화면이 나온다)
 * @param topicId         이 문서가 이어진 주제 id(topic_queue). 이어지지 않았으면 {@code null}
 * @param editions        이 주제에 실제로 있는 편, 읽는 순서(개념편·입문편·심화편). 이 문서도 들어 있다.
 *                        두 편 이상일 때만 채우고, 아니면 빈 목록이다(2026-12-04, 개념편)
 */
public record DocumentDetailResponse(
        Long id,
        DomainCode domain,
        String domainLabel,
        String title,
        String slug,
        String contentMd,
        String source,
        List<String> tags,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String edition,
        String counterpartSlug,
        Long topicId,
        List<EditionLink> editions
) {
    public record EditionLink(String slug, String label) {
    }

    /**
     * 짝을 모르는 자리에서 쓴다(관리자 등록·수정 응답). 편 정보는 비운다.
     *
     * <p>여기서 짝을 찾지 않는 이유: 관리자 응답은 방금 저장한 것을 되돌려 주는 자리라
     * 화면이 배지를 쓰지 않는다. 쓰지도 않을 값을 위해 조회를 한 번 더 하지 않는다.
     *
     * @param domainLabel 화면 표기 이름. DTO의 정적 팩터리는 스프링 빈({@code DomainCatalog})에
     *                    닿을 수 없으므로 부르는 서비스가 미리 찾아 넘긴다(Task 4 규칙)
     */
    public static DocumentDetailResponse from(Document d, String domainLabel) {
        return withEdition(d, domainLabel, null);
    }

    /**
     * 짝이 있는지 아는 자리에서 쓴다(학습자 단건 조회).
     *
     * @param domainLabel     화면 표기 이름 — {@link #from} 참고
     * @param counterpartSlug 실제로 존재하는 짝의 slug. 짝이 없으면 {@code null}
     */
    public static DocumentDetailResponse withEdition(Document d, String domainLabel, String counterpartSlug) {
        return withEditions(d, domainLabel, counterpartSlug, List.of(), false);
    }

    /**
     * 세 편을 아는 자리(학습자 단건 조회). 편 이름은 짝이 있거나 다른 편이 하나라도 있으면 단다 —
     * 개념편과 입문편만 있는 주제의 입문편은 심화편 짝이 없어도 「입문편」이다
     *
     * @param trimmedTopic 대기열에서 편을 끈 주제의 문서면 true. 짝이 없어도 편 이름을 단다
     */
    public static DocumentDetailResponse withEditions(Document d, String domainLabel, String counterpartSlug,
                                                      List<EditionLink> editions, boolean trimmedTopic) {
        boolean labelled = trimmedTopic || counterpartSlug != null || editions.size() > 1;
        return new DocumentDetailResponse(
                d.getId(),
                d.getDomain(),
                domainLabel,
                d.getTitle(),
                d.getSlug(),
                d.getContentMd(),
                d.getSource(),
                d.getTags().stream().map(Tag::getName).toList(),
                d.getCreatedAt(),
                d.getUpdatedAt(),
                labelled ? DocumentEditions.labelOf(d.getSlug()) : null,
                counterpartSlug,
                d.getTopicId(),
                editions
        );
    }
}
