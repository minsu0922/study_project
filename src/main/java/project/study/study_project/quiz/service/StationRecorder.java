package project.study.study_project.quiz.service;

import project.study.study_project.quiz.domain.Submission;

/**
 * 맞힌 제출을 받아 역에 불을 켠다. 노선도 패키지가 구현한다 — 인터페이스가 여기 있는 이유는
 * {@link SubmissionListener}와 같다. 듣는 쪽과 나눈 이유는 결과를 채점 응답에 실어야 해서다.
 */
public interface StationRecorder {

    /** {@link QuizService#submit}이 같은 트랜잭션 안에서 부른다. */
    void record(Long userId, Submission submission);
}
