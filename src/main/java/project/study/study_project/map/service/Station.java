package project.study.study_project.map.service;

import project.study.study_project.global.common.DomainCode;

import java.util.List;

/**
 * 노선도의 역 하나 — 개념 주제, 또는 주제 없이 나온 문서.
 *
 * @param id   주제 번호. 주제 없는 문서의 역은 문서 번호에 음수 부호를 붙인다
 * @param docs 공개된 편. 문서를 준비 중인 역은 비어 있다
 * @param code 자바 코드 노선의 역(코드 주제)이다. 문서가 없고, 문제는 problem.topic_id로 묶인다
 */
record Station(Long id, DomainCode domain, String title, String shortName, String description, List<Doc> docs,
               boolean code) {

    Station(Long id, DomainCode domain, String title, String shortName, String description, List<Doc> docs) {
        this(id, domain, title, shortName, description, docs, false);
    }

    record Doc(Long id, String slug, String title, boolean advanced) {
    }
}
