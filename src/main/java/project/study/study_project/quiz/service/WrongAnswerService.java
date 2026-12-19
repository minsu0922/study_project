package project.study.study_project.quiz.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.DomainCount;
import project.study.study_project.global.common.SearchKeyword;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.domain.Submission;
import project.study.study_project.quiz.dto.WrongAnswerItem;
import project.study.study_project.quiz.repository.SubmissionRepository;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 오답노트 서비스 — 내 오답을 문제당 최신 1건으로 집계해 반환. 스펙은 docs/03, 설계는 ADR-0002.
 *
 * <p>별도 오답 테이블 없이 Submission을 조회로 유도한다(파생 뷰). "다시 풀어서 맞힌 문제"도
 * 과거에 틀린 적이 있으면 목록에 남는다 — MVP는 "틀린 적 있는 문제 = 복습 대상"으로 취급하고,
 * 복습 완료 처리 같은 상태 관리는 로드맵 4(ReviewItem 분리)의 몫이다.
 */
@Service
@RequiredArgsConstructor
public class WrongAnswerService {

    private final SubmissionRepository submissionRepository;
    /** 근거 문서 링크의 실재 확인용(docs/15 3단계). */
    private final DocumentRepository documentRepository;

    /**
     * 오답노트 페이지 조회.
     *
     * <p>{@code @Transactional(readOnly = true)}: Problem은 fetch join으로 함께 오지만,
     * 객관식 답 표기 변환이 보기(choices — LAZY 컬렉션)에 접근하므로 트랜잭션 경계 안에서
     * DTO 조립까지 끝낸다. 보기 로딩의 N+1은 default_batch_fetch_size로 완화(퀴즈 조회와 동일).
     *
     * @param userId JWT에서 꺼낸 사용자 id — 남의 오답노트는 구조적으로 조회 불가
     * @param domain 도메인 필터(선택)
     */
    @Transactional(readOnly = true)
    public PageResponse<WrongAnswerItem> getWrongAnswers(Long userId, DomainCode domain, Pageable pageable) {
        return getWrongAnswers(userId, domain, null, pageable);
    }

    /** 오답노트 옆 기둥의 분야별 수 — 틀린 적 있는 문제 수(목록이 문제당 한 줄이라). */
    @Transactional(readOnly = true)
    public List<DomainCount> domainCounts(Long userId) {
        return submissionRepository.countWrongProblemsByDomain(userId).stream()
                .map(r -> new DomainCount(r.getDomain().value(), r.getCnt()))
                .toList();
    }

    /** @param q 문제 제목·지문 검색어. 비면 거르지 않는다 */
    @Transactional(readOnly = true)
    public PageResponse<WrongAnswerItem> getWrongAnswers(Long userId, DomainCode domain, String q, Pageable pageable) {
        Page<Submission> page = submissionRepository.findLatestWrongAnswers(
                userId, domain, SearchKeyword.likePattern(q), pageable);
        // 이 페이지에 실제로 존재하는 근거 문서 slug를 <한 번에> 조회해 둔다(아래 메서드 주석).
        Set<String> existingSlugs = findExistingDocumentSlugs(page.getContent());
        return PageResponse.from(page.map(s -> toItem(s, existingSlugs)));
    }

    /**
     * 지정한 문제들의 오답 카드 — 복습 화면이 목록 한 쪽(10문제)의 펼칠 내용을 한 번에 받는다.
     * 개수는 {@link #MAX_IDS}로 자른다. 목록 길이가 곧 IN 쿼리 크기라서다.
     */
    @Transactional(readOnly = true)
    public List<WrongAnswerItem> getWrongAnswersOf(Long userId, List<Long> problemIds) {
        if (problemIds == null || problemIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = problemIds.size() > MAX_IDS ? problemIds.subList(0, MAX_IDS) : problemIds;
        List<Submission> found = submissionRepository.findLatestWrongAnswersOf(userId, ids);
        Set<String> existingSlugs = findExistingDocumentSlugs(found);
        return found.stream().map(s -> toItem(s, existingSlugs)).toList();
    }

    /** problemIds 상한 — 복습 API(ReviewService)와 같은 값 */
    private static final int MAX_IDS = 50;

    /**
     * 이 페이지의 문제들이 가리키는 근거 문서 중 <b>실제로 있는 것</b>의 slug 집합.
     *
     * <p><b>왜 미리 한 번에 조회하나.</b> 항목마다 {@code existsBySlug}를 부르면 한 화면(20건)에
     * 쿼리가 20번 나간다 — 전형적인 N+1이다. slug를 모아 {@code IN} 한 방으로 묻고 집합으로
     * 만들어 두면 변환 단계는 메모리 조회만 한다.
     *
     * <p>slug를 가진 문제가 하나도 없으면 <b>조회 자체를 하지 않는다</b>. 지금은 대부분의 문제가
     * 근거 문서 없이 만들어진 옛 문제라 이 경우가 흔하고, 게다가 빈 목록으로 {@code IN ()}을
     * 만들면 문법 오류가 난다.
     */
    private Set<String> findExistingDocumentSlugs(List<Submission> submissions) {
        Set<String> slugs = submissions.stream()
                .map(s -> s.getProblem().getDocumentSlug())
                .filter(slug -> slug != null && !slug.isBlank())
                .collect(Collectors.toSet());
        if (slugs.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(documentRepository.findExistingSlugs(slugs));
    }

    /** Submission → 표시용 DTO. 답 표기 변환(choiceId → 보기 text 등)은 AnswerDisplay 규칙을 쓴다. */
    private WrongAnswerItem toItem(Submission s, Set<String> existingSlugs) {
        Problem p = s.getProblem();
        String slug = p.getDocumentSlug();
        return new WrongAnswerItem(
                p.getId(),
                p.getDomain(),
                p.getDifficulty(),
                p.getType(),
                p.getQuestion(),
                AnswerDisplay.userAnswerOf(p, s.getUserAnswer()),
                AnswerDisplay.correctAnswerOf(p),
                p.getExplanation(),
                s.getSubmittedAt(),
                // 존재하지 않는 문서를 가리키면 null — 화면이 죽은 링크를 걸지 않게 한다.
                //
                // slug != null 검사가 앞에 있어야 한다: existingSlugs는 Set.of()/Set.copyOf()로 만든
                // 불변 Set인데, 이 계열은 contains(null)에서 그냥 false를 주지 않고 NPE를 던진다
                // (java.util.ImmutableCollections는 null 질의를 아예 거부한다). 근거 문서 없이 만든
                // 문제는 slug가 null이고 그런 문제가 대부분이라, 이 검사가 빠지면 오답노트 전체가
                // 500으로 무너진다 — 2026-08-20에 실제로 그 상태였다.
                // (QuizService.existingDocumentSlug는 같은 자리에서 null을 먼저 걸러 낸다)
                slug != null && existingSlugs.contains(slug) ? slug : null,
                // 내가 고른 그 보기가 왜 틀렸는지(V15). 보기 로딩은 위 표기 변환이 이미
                // 일으키므로 쿼리가 더 나가지 않는다 — 같은 컬렉션을 한 번 더 훑을 뿐이다.
                AnswerDisplay.userAnswerRationaleOf(p, s.getUserAnswer()),
                p.getCode(),
                p.getCodeFocusLine(),
                p.getCodeLanguage(),
                p.getTitle()
        );
    }
}
