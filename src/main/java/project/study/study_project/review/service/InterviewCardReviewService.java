package project.study.study_project.review.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.domain.Document;
import project.study.study_project.review.domain.InterviewCardReview;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.review.dto.InterviewCardGradeRequest;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.review.repository.InterviewCardReviewRepository;
import project.study.study_project.document.support.InterviewQuestions;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;


import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 면접 질문 카드 복습(docs/learning/36 2단계). 간격과 하루 경계는 문제 복습과 같은 규칙을 쓴다.
 * 문제 복습과 달리 졸업 뒤 재확인은 없다: 사다리 끝에서 알았다를 고르면 행을 지운다.
 */
@Service
@RequiredArgsConstructor
public class InterviewCardReviewService {

    private static final int[] INTERVAL_DAYS = ReviewService.INTERVAL_DAYS;
    private static final int MAX_DUE = 50;

    private final InterviewCardReviewRepository reviewRepository;
    private final DocumentRepository documentRepository;

    @Transactional
    public void grade(Long userId, InterviewCardGradeRequest request) {
        grade(userId, request, LocalDateTime.now());
    }

    @Transactional
    public void grade(Long userId, InterviewCardGradeRequest request, LocalDateTime now) {
        // 화면이 보낸 slug·질문이 실제 카드인지 본다. 아무 글자나 받으면 복습에 유령 행이 쌓인다
        findCard(request.slug(), request.question())
                .orElseThrow(() -> new BusinessException(ErrorCode.DOC_003));
        Optional<InterviewCardReview> found = reviewRepository
                .findByUserIdAndDocumentSlugAndQuestion(userId, request.slug(), request.question());
        if (!request.knew()) {
            found.ifPresentOrElse(
                    r -> r.resetToStart(ReviewService.dueAfter(now, INTERVAL_DAYS[0])),
                    () -> reviewRepository.save(new InterviewCardReview(userId, request.slug(), request.question(),
                            ReviewService.dueAfter(now, INTERVAL_DAYS[0]))));
            return;
        }
        // 복습에 없던 카드를 알았다면 기록할 것이 없다
        found.ifPresent(r -> {
            int next = r.getStage() + 1;
            if (next >= INTERVAL_DAYS.length) {
                reviewRepository.delete(r);
            } else {
                r.promote(next, ReviewService.dueAfter(now, INTERVAL_DAYS[next]));
            }
        });
    }

    /** 때가 된 카드, 오래 밀린 것부터. 문서가 바뀌어 질문이 사라진 행은 건너뛴다 */
    @Transactional(readOnly = true)
    public List<InterviewCard> due(Long userId, LocalDateTime now) {
        List<InterviewCardReview> rows = reviewRepository
                .findByUserIdAndNextReviewAtLessThanEqualOrderByNextReviewAt(userId, now, PageRequest.of(0, MAX_DUE));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, Document> docs = documentRepository
                .findBySlugInAndHiddenFalse(rows.stream().map(InterviewCardReview::getDocumentSlug).distinct().toList())
                .stream().collect(Collectors.toMap(Document::getSlug, Function.identity()));
        return rows.stream()
                .map(r -> Optional.ofNullable(docs.get(r.getDocumentSlug())).flatMap(d -> cardOf(d, r.getQuestion())))
                .flatMap(Optional::stream)
                .toList();
    }

    private Optional<InterviewCard> findCard(String slug, String question) {
        return documentRepository.findBySlug(slug).filter(d -> !d.isHidden()).flatMap(d -> cardOf(d, question));
    }

    private static Optional<InterviewCard> cardOf(Document d, String question) {
        return InterviewQuestions.parse(d.getContentMd()).stream()
                .filter(qa -> qa.question().equals(question))
                .findFirst()
                .map(qa -> new InterviewCard(d.getSlug(), d.getTitle(), d.getDomain().value(), qa.question(), qa.answerMd()));
    }
}
