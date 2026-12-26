package project.study.study_project.review.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import project.study.study_project.review.domain.InterviewCardReview;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InterviewCardReviewRepository extends JpaRepository<InterviewCardReview, Long> {

    Optional<InterviewCardReview> findByUserIdAndDocumentSlugAndQuestion(Long userId, String documentSlug, String question);

    /** 때가 된 카드, 오래 밀린 것부터 */
    List<InterviewCardReview> findByUserIdAndNextReviewAtLessThanEqualOrderByNextReviewAt(
            Long userId, LocalDateTime now, Pageable pageable);
}
