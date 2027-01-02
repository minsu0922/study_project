package project.study.study_project.quiz.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.SearchKeyword;
import project.study.study_project.global.common.Texts;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.quiz.dto.ProblemListItem;
import project.study.study_project.quiz.dto.StudySummaryResponse;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.repository.SubmissionRepository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 학습자 문제 목록 화면(docs/18) — 목록 한 판과 통계 요약(2026-08-29 신설).
 *
 * <p>이 화면의 유일한 목적은 <b>다음에 풀 문제 하나를 30초 안에 고르게 하는 것</b>이다.
 * 그래서 여기서 만드는 값들은 전부 그 선택에 쓰이는 것만 있다 — 무엇을 안 풀었나(state),
 * 언제 마지막으로 건드렸나(lastAttemptedAt), 지금 복습할 때인가(reviewDue).
 *
 * <p><b>퀴즈 풀이(QuizService)와 갈라 둔 이유</b>: 저쪽은 "문제를 내고 채점한다"이고 여기는
 * "무엇을 풀지 고르게 한다"다. 재료는 겹치지만 한 클래스에 넣으면 채점 규칙을 고치러 들어온
 * 사람이 목록 정렬 코드를 함께 읽어야 한다.
 */
@Service
@RequiredArgsConstructor
public class ProblemListService {

    private final ProblemRepository problemRepository;
    private final SubmissionRepository submissionRepository;
    private final DueReviewCounter dueReviewCounter;

    /** 목록·진척 카드의 분야 표기 이름 — 관리 화면이 고친 이름을 그대로 싣는다(Task 4). */
    private final DomainCatalog domainCatalog;

    /**
     * 목록 한 판.
     *
     * <p>기준 시각을 여기서 한 번 읽어 쿼리에 넘긴다. 쿼리 안에서 현재 시각을 읽으면 같은
     * 요청 안에서도 값이 흔들리고, 테스트에서 "복습 차례"를 만들 방법이 없어진다.
     *
     * @param state {@code null}이면 상태를 가리지 않는다
     * @param onlyDue {@code true}면 지금 복습 차례인 문제만
     */
    @Transactional(readOnly = true)
    public PageResponse<ProblemListItem> getList(Long userId, DomainCode domain, Difficulty difficulty,
                                                 ProblemListItem.SolveState state, boolean onlyDue,
                                                 String keyword, String documentSlug,
                                                 Pageable pageable) {
        return getList(userId, domain, difficulty, state, onlyDue, keyword, documentSlug, null, false, pageable);
    }

    /**
     * @param station  노선도의 역(주제 번호). 그 역의 편에 묶인 문제와, 코드 역이면 그 주제의 코드 문제
     * @param codeLine 자바 코드 노선의 문제만(코드 주제에 이어진 문제)
     */
    @Transactional(readOnly = true)
    public PageResponse<ProblemListItem> getList(Long userId, DomainCode domain, Difficulty difficulty,
                                                 ProblemListItem.SolveState state, boolean onlyDue,
                                                 String keyword, String documentSlug, Long station,
                                                 boolean codeLine, Pageable pageable) {
        return getList(userId, domain, difficulty, null, state, onlyDue, keyword, documentSlug, station, codeLine,
                pageable);
    }

    /** @param type {@code null}이면 유형을 가리지 않는다 */
    @Transactional(readOnly = true)
    public PageResponse<ProblemListItem> getList(Long userId, DomainCode domain, Difficulty difficulty,
                                                 ProblemType type, ProblemListItem.SolveState state,
                                                 boolean onlyDue, String keyword, String documentSlug,
                                                 Long station, boolean codeLine, Pageable pageable) {
        LocalDateTime now = LocalDateTime.now();
        return PageResponse.from(problemRepository
                .findListForUser(userId, domain, difficulty, type,
                        SearchKeyword.likePattern(keyword), Texts.trimToNull(documentSlug), station, codeLine,
                        state == null ? null : state.name(), onlyDue, now, pageable)
                .map(row -> new ProblemListItem(
                        row.getId(),
                        row.getTitle(),
                        row.getDomain(),
                        domainCatalog.displayName(row.getDomain()),
                        row.getDifficulty(),
                        row.getType(),
                        row.getLastAttemptedAt(),
                        stateOf(row),
                        row.getDueCount() > 0,
                        row.getDocumentSlug(),
                        row.getTopicId())));
    }

    /**
     * 개수 → 상태. 판정 규칙이 <b>한 곳에만</b> 있어야 목록과 통계 카드가 같은 말을 한다.
     *
     * <p>맞힌 적이 있으면 마지막 시도가 오답이어도 {@code CORRECT}다(사용자 결정, DTO 주석 참고).
     * "지금도 아는지"는 {@code reviewDue}가 따로 말한다.
     */
    private ProblemListItem.SolveState stateOf(ProblemRepository.ProblemListRow row) {
        if (row.getCorrectCount() > 0) {
            return ProblemListItem.SolveState.CORRECT;
        }
        return row.getAttemptCount() > 0
                ? ProblemListItem.SolveState.WRONG
                : ProblemListItem.SolveState.UNSOLVED;
    }

    /**
     * 통계 카드 + 분야별 진척.
     *
     * <p>"이번 주"의 시작은 <b>월요일 0시</b>다. 일요일 시작을 쓰면 주말에 몰아 푸는 사람에게
     * 토·일이 서로 다른 주로 갈린다. ISO 기준이기도 하다.
     */
    @Transactional(readOnly = true)
    public StudySummaryResponse getSummary(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime weekStart = LocalDate.now().with(DayOfWeek.MONDAY).atStartOfDay();

        var overall = submissionRepository.aggregateOverall(userId);
        // 제출이 0건이면 정답률은 0%가 아니라 "없음"이다 — 0%(다 틀렸다)와 정반대 신호라
        // 뭉개면 안 된다(대시보드 정답률에서 이미 배운 구분).
        Integer correctRate = (overall == null || overall.getTotal() == 0) ? null
                : (int) Math.round(
                        (overall.getCorrectCount() == null ? 0L : overall.getCorrectCount()) * 100.0
                                / overall.getTotal());

        var stats = new StudySummaryResponse.Stats(
                // "얼마나 했나"와 "얼마나 아나"는 다른 질문이라 값이 둘이다(Stats 주석 참고)
                submissionRepository.countAttemptedProblems(userId),
                submissionRepository.countSolvedProblems(userId),
                correctRate,
                submissionRepository.countAttemptedProblemsSince(userId, weekStart),
                dueReviewCounter.countDue(userId, now));

        return new StudySummaryResponse(stats, domainProgress(userId));
    }

    /**
     * 분야별 진척 — <b>모든 분야를 0으로라도 채워</b> 돌려준다.
     *
     * <p>집계 쿼리는 해당 행이 없는 분야를 아예 안 준다(GROUP BY의 성질). 그대로 내려보내면
     * 화면에서 <b>손대지 않은 분야가 사라져</b>, 정작 "여기부터 해 볼까"의 후보가 안 보인다.
     * 빠진 분야를 만들려면 분야 목록이 필요한데, 그 출처는 등록부(DB)다 —
     * {@link DomainCatalog#all()}로 <b>지금 등록된 모든 분야</b>를 읽어 채운다(Task 7, 2026-09-22).
     * 예전에는 {@code DefaultDomains.codes()}(기본 11개 고정값)를 썼는데, 그러면 관리자가 화면에서
     * 새 분야를 추가해도 이 사이드바에는 재배포 전까지 나타나지 않았다 — "화면에서 늘린 분야가
     * 배치까지 닿아야 한다"는 이 작업의 목표를, 학습자가 매일 보는 바로 이 화면에서는 지키지
     * 못하고 있던 셈이다.
     *
     * <h2>왜 조인 한 방으로 안 묶나</h2>
     *
     * <p>분자(내가 맞힌 수)와 분모(전체 문제 수)는 출처가 다르다 — 앞은 내 제출 이력,
     * 뒤는 문제 테이블. SQL 하나로 묶을 수도 있지만 그러면 <b>제출이 0건인 분야가 조인에서
     * 떨어져 나가</b>, 위의 "빈 칸을 0으로 채우는" 장치가 다시 깨진다. 그 사고는 아무 문제도
     * 안 푼 새 사용자에게만 나타나서 개발 중에는 잘 안 보인다.
     *
     * <p>대가는 쿼리가 하나 는다는 것인데, 둘 다 분야 수(여덟)만큼의 행만 돌려주는
     * 집계라 무겁지 않다. 이 화면은 필터를 바꿔도 다시 부르지 않는다(위 주석 참고).
     */
    private List<StudySummaryResponse.DomainProgress> domainProgress(Long userId) {
        // 예전엔 EnumMap. 두 맵은 getOrDefault 조회에만 쓰이고, 응답 순서는 아래 domainCatalog.all()이
        // 정한다(등록부의 sortOrder 순) — 맵 순서는 밖으로 드러나지 않으므로 HashMap이면 된다.
        Map<DomainCode, Long> solved = new HashMap<>();
        submissionRepository.countSolvedByDomain(userId)
                .forEach(row -> solved.put(row.getDomain(), row.getSolved()));

        Map<DomainCode, Long> total = new HashMap<>();
        problemRepository.countGroupByDomain()
                .forEach(row -> total.put(row.getDomain(), row.getCnt()));

        // entry.displayName()을 그대로 쓴다 — all()이 이미 "지금" 값을 한 번에 읽어 왔으므로
        // 분야마다 domainCatalog.displayName(code)를 따로 불러 DB를 다시 왕복할 이유가 없다.
        return domainCatalog.all().stream()
                .map(entry -> new StudySummaryResponse.DomainProgress(
                        entry.code(),
                        entry.displayName(),
                        solved.getOrDefault(entry.code(), 0L),
                        total.getOrDefault(entry.code(), 0L)))
                .toList();
    }
}
