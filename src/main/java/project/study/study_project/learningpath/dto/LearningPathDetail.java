package project.study.study_project.learningpath.dto;

import java.util.List;

/** 로드맵 상세 — 코스 머리말과 단계별 내 진도. */
public record LearningPathDetail(
        LearningPathSummary summary,
        List<StepItem> steps
) {

    /**
     * @param seq           편마다 하나인 순번. 단계 문제를 받는 주소에 쓴다
     * @param stepNo        화면에 적는 단계 번호. 같은 주제의 편은 번호가 같다
     * @param documentSlug  문서 단계면 차 있다. 화면이 [문서 읽기] 링크를 건다
     * @param documentTitle 문서 단계의 문서 제목(= 단계 이름)
     * @param topicId       코드 단계의 코드 주제(자바 코드 노선의 역 번호). 주제 없는 코드 문제를 모은 단계와 문서 단계는 null
     * @param done          단계 문제를 전부 맞혔다
     * @param otherEditions 같은 주제의 공개된 다른 편 slug. 코스에 없는 편도 화면이 칩으로 잇는다
     */
    public record StepItem(
            int seq,
            int stepNo,
            String title,
            String edition,
            String documentSlug,
            Long topicId,
            long total,
            long attempted,
            long solved,
            boolean done,
            List<String> otherEditions
    ) {
    }
}
