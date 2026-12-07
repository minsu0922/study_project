package project.study.study_project.review.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.SearchKeyword;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.domain.Submission;
import project.study.study_project.quiz.service.DueReviewCounter;
import project.study.study_project.quiz.service.SubmissionListener;
import project.study.study_project.review.domain.ReviewItem;
import project.study.study_project.review.domain.ReviewStatus;
import project.study.study_project.review.dto.ReviewCounts;
import project.study.study_project.review.dto.ReviewListItem;
import project.study.study_project.global.common.DomainCount;
import project.study.study_project.review.dto.ReviewTodayItem;
import project.study.study_project.review.repository.ReviewItemRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 복습 추천 서비스 — 간격 사다리 상태 전이 + 복습 목록 조회. 스펙은 docs/10, 결정은 ADR-0004.
 *
 * <p><b>간격 사다리(망각곡선)</b>: 복습할 때마다 잊는 속도가 느려지므로 복습 간격을
 * 1 → 3 → 7 → 14 → 30일로 점점 벌린다. 틀리면 처음(1일)으로 리셋, 마지막 칸에서 맞히면 졸업.
 * 여기서 "며칠 뒤"는 24시간 단위가 아니라 <b>학습일</b> 단위다({@link #dueAfter} 참고).
 *
 * <p><b>쓰기 경로는 {@link #onSubmission} 하나뿐</b> — 별도 "복습 제출" API를 만들지 않고
 * 기존 채점 경로(QuizService.submit)가 이 메서드를 부른다. 채점 경로가 하나면 ReviewItem
 * 갱신 규칙도 한 곳에만 존재한다(정합성 관리 지점 최소화, docs/10).
 */
@Service
@RequiredArgsConstructor
public class ReviewService implements SubmissionListener, DueReviewCounter {

    /**
     * 간격 사다리 — index가 stage, 값이 "그 칸에서 다음 복습까지 며칠"인지다(docs/10, ADR-0004).
     * SM-2 같은 적응형 알고리즘 대신 고정 배열인 이유: 자가 평가 입력(얼마나 쉬웠는지)이 없는
     * MVP에서는 조절할 근거 데이터가 없다. 값 변경은 이 상수 수정으로 끝난다(ADR 재검토 대상 아님).
     * public인 이유: 테스트가 기대 간격을 여기서 읽는다 — 사다리 값을 바꾸면 테스트도 따라온다.
     */
    public static final int[] INTERVAL_DAYS = {1, 3, 7, 14, 30};

    /**
     * 학습일이 바뀌는 기준 시각 — 새벽 4시.
     *
     * <p><b>왜 자정이 아닌가.</b> 밤 12시를 넘겨 공부하는 사람이 있다. 새벽 1시에 푼 것을
     * 벌써 "다음 날"로 세면 그 사람은 한자리에 앉아 이틀 치 복습을 받게 된다. 경계를 새벽
     * 4시에 두면 자정을 넘긴 공부가 전날 몫으로 남는다(간격 반복 도구들의 관행).
     */
    private static final LocalTime DAY_ROLLOVER = LocalTime.of(4, 0);

    /**
     * 졸업생을 다시 확인해 보기까지의 간격(일) — 사다리 마지막 칸(30일)의 두 배(2026-09-05).
     *
     * <p>왜 두 배인가: 졸업은 "30일 간격을 한 번 통과했다"는 뜻이지 영구 보증이 아니다. 그렇다고
     * 곧바로 다시 물으면 졸업이라는 말이 무색해지므로, 통과한 간격보다 확실히 긴 값을 골랐다.
     * 근거 데이터가 있어서 60일인 게 아니라 "30일보다 눈에 띄게 길다"가 기준이다 — 사용자
     * 기록이 쌓이면 조정할 값이다.
     */
    public static final int GRADUATION_RECHECK_DAYS = 60;

    /** 목록 조회 size 상한(docs/10). 정책은 서비스 책임(QuizService.MAX_SIZE와 같은 판단). */
    private static final int MAX_SIZE = 50;

    private final ReviewItemRepository reviewItemRepository;

    /** 응답의 분야 표기 이름 — 관리 화면이 고친 이름을 그대로 싣는다(Task 4). */
    private final DomainCatalog domainCatalog;

    /** 복습 현황 옆 기둥의 수 — 분야별(두 상태 합)과 상태별. 쿼리 한 번으로 둘 다 낸다. */
    @Transactional(readOnly = true)
    public ReviewCounts getCounts(Long userId) {
        Map<String, Long> byDomain = new LinkedHashMap<>();
        long learning = 0;
        long graduated = 0;
        for (ReviewItemRepository.DomainStatusCount r : reviewItemRepository.countByDomainAndStatus(userId)) {
            byDomain.merge(r.getDomain().value(), r.getCnt(), Long::sum);
            if (r.getStatus() == ReviewStatus.GRADUATED) graduated += r.getCnt();
            else learning += r.getCnt();
        }
        List<DomainCount> domains = byDomain.entrySet().stream()
                .map(e -> new DomainCount(e.getKey(), e.getValue())).toList();
        long[] stages = new long[INTERVAL_DAYS.length];
        reviewItemRepository.countLearningByStage(userId).forEach(r -> {
            if (r.getStage() >= 0 && r.getStage() < stages.length) stages[r.getStage()] = r.getCnt();
        });
        return new ReviewCounts(domains, learning, graduated, java.util.Arrays.stream(stages).boxed().toList());
    }

    /**
     * "지금부터 {@code days}일 뒤"의 복습 예정 시각 — <b>시각이 아니라 학습일로 센다</b>.
     *
     * <p><b>왜 {@code now.plusDays(days)}가 아닌가(2026-09-05 수정).</b> 그건 정확히 24시간
     * 뒤다. 밤 10시에 틀린 문제는 다음 날 밤 10시에야 복습 목록에 오른다. 그런데 사람은
     * 대개 비슷한 시간대에 공부하므로, 매일 저녁 9시에 들어오는 사용자는 <b>거의 매번</b>
     * "오늘 복습할 문제가 없어요"를 보게 된다 — 어제 틀린 문제가 한 시간 차이로 안 뜬다.
     * 간격 반복에서 "하루"는 24시간이 아니라 <b>공부하는 하루</b>여야 한다.
     *
     * <p>그래서 지금이 어느 학습일인지 먼저 정하고({@link #DAY_ROLLOVER} 기준), 거기에
     * {@code days}를 더한 날이 열리는 시각(새벽 4시)을 예정 시각으로 삼는다. 그 결과 실제
     * 간격은 {@code days-1}일 남짓에서 {@code days}일 사이로 <b>짧아지는 쪽</b>으로 흔들린다.
     * 늦은 밤에 풀수록 짧아지는 셈인데(밤 11시 → 5시간 뒤), 하루가 통째로 밀려 복습을 아예
     * 못 하는 것보다 몇 시간 이른 편이 낫다고 봤다. 간격의 정확도보다 "들어오면 할 게 있다"가
     * 이 기능의 값어치다.
     *
     * <p><b>{@code static} 순수 함수인 이유</b>: 경계값(밤 11시·새벽 1시·4시 정각)은 안에서
     * {@code now()}를 부르는 한 테스트할 수 없다. {@code Clock} 빈을 주입하는 방법도 있지만,
     * 시각을 인자로 받게 하면 빈 구성이라는 비용 없이 테스트가 원하는 시각을 직접 넣는다.
     * {@code public}인 이유는 {@link #INTERVAL_DAYS}와 같다 — 통합 테스트가 기대값을 여기서
     * 얻어 가므로, 규칙을 바꾸면 테스트가 저절로 따라온다.
     *
     * @param now  기준 시각(보통 {@code LocalDateTime.now()})
     * @param days 사다리 간격(일)
     */
    public static LocalDateTime dueAfter(LocalDateTime now, int days) {
        // 새벽 4시 전이면 아직 어제의 학습일이다 — 자정 넘겨 푼 것을 전날 공부로 친다.
        LocalDate studyDay = now.toLocalTime().isBefore(DAY_ROLLOVER)
                ? now.toLocalDate().minusDays(1)
                : now.toLocalDate();
        return studyDay.plusDays(days).atTime(DAY_ROLLOVER);
    }

    /**
     * 채점 결과를 사다리에 반영한다 — QuizService.submit()이 Submission 저장 직후 호출.
     *
     * <p>상태 전이 표(docs/10 — 이 표가 곧 이 메서드의 명세):
     * <table>
     *   <tr><th>결과</th><th>항목 없음</th><th>LEARNING</th><th>GRADUATED</th></tr>
     *   <tr><td>오답</td><td>생성(stage 0, 다음 학습일)</td><td>stage−1 강등 + 다음 학습일</td>
     *       <td>LEARNING 복귀 + stage 0</td></tr>
     *   <tr><td>정답</td><td>아무것도 안 함</td><td>예정일이 지났으면 stage+1(마지막 칸이면 졸업),
     *       아직이면 그대로</td><td>재확인일이 지났으면 다음 재확인으로 미룸, 아직이면 그대로</td></tr>
     * </table>
     *
     * <p><b>{@code Propagation.MANDATORY}</b>: 반드시 호출자(submit)의 트랜잭션에 합류만 하고,
     * 트랜잭션 없이 단독 호출되면 예외를 던진다. "채점·이력은 남았는데 복습 상태만 안 바뀐"
     * 어중간한 상태를 금지하는 설계(docs/10)를 애노테이션으로 강제하는 것 — 나중에 누가
     * 트랜잭션 밖에서 부르면 조용히 어긋나는 대신 즉시 실패한다.
     *
     * <p><b>동시 제출 경합</b>: 같은 문제를 동시에 2번 제출하면(더블클릭) 둘 다 "항목 없음"으로
     * 보고 INSERT를 시도할 수 있다 — 이때 중복 행을 막는 건 이 코드가 아니라 DB의 UNIQUE
     * 제약(V4)이다. 한쪽이 제약 위반으로 실패하면 그 제출 트랜잭션째 롤백되는데, 더블클릭
     * 중복 제출은 하나만 성공하면 충분하므로 재시도 로직은 넣지 않았다(의도된 단순화).
     *
     * <p><b>예정일 전 정답은 사다리를 움직이지 않는다(2026-09-05 변경)</b>: 원래는 "미리 푼
     * 사용자를 승급 안 시키는 게 더 이상하다"고 보고 언제 맞히든 승급시켰다. 그런데 문제 목록에
     * 문제를 지목해 푸는 경로(`/quiz.html?problemId=N`)가 생기면서, 같은 문제를 <b>연달아 다섯 번
     * 맞히면 1분 만에 졸업</b>하는 길이 열렸다. 30일 간격까지 올라간 문제가 실제로는 1분 만에
     * 추천에서 사라지는 것이라, 간격 반복이라는 기능 자체가 무의미해진다.
     *
     * <p>고친 방법은 조건 하나다 — 예정일 전 정답이면 아무것도 하지 않는다. 이 한 줄이
     * <b>연속 승급을 통째로 막는다</b>: 승급하면 예정일이 미래로 밀리므로, 바로 다음 정답은
     * 자동으로 "예정일 전"이 되기 때문이다. 하루 몇 회 제한 같은 별도 장치가 필요 없다.
     *
     * <p><b>정답과 오답을 다르게 대하는 이유(비대칭)</b>: 예정일 전 <b>오답</b>은 그대로 리셋한다.
     * 방금 본 문제를 맞히는 것은 기억이 아직 남아 있다는 뜻이라 정보가 거의 없지만, 틀리는 것은
     * 언제 나와도 "모른다"는 확실한 신호다. 사다리는 모른다는 신호에는 항상 반응해야 한다.
     *
     * <p><b>치른 값</b>: 일부러 미리 복습한 사용자에게 아무 일도 일어나지 않는다. 원래 우려가
     * 그대로 살아난 셈인데, "미리 푼 보람이 없다"보다 "5초 만에 졸업해 복습이 사라진다" 쪽이
     * 이 기능을 더 크게 망가뜨린다고 판단했다(docs/10).
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onSubmission(Long userId, Submission submission) {
        onSubmission(userId, submission.getProblem(), submission.isCorrect());
    }

    @Override
    @Transactional(readOnly = true)
    public long countDue(Long userId, LocalDateTime now) {
        return reviewItemRepository.countDue(userId, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void onSubmission(Long userId, Problem problem, boolean correct) {
        Optional<ReviewItem> found = reviewItemRepository.findByUserIdAndProblemId(userId, problem.getId());
        LocalDateTime now = LocalDateTime.now();

        if (!correct) {
            if (found.isEmpty()) {
                // 처음 틀림 → 사다리 진입. 첫 복습은 첫 칸 간격(1일) 뒤 = 다음 학습일.
                reviewItemRepository.save(
                        ReviewItem.firstWrong(userId, problem, dueAfter(now, INTERVAL_DAYS[0])));
            } else {
                ReviewItem item = found.get();
                if (item.getStatus() == ReviewStatus.GRADUATED) {
                    // 졸업생이 틀림 → 맨 아래 칸으로. 오래전에 통과한 뒤 통째로 잊은 것이므로
                    // 처음부터가 맞다. LEARNING 복귀는 엔티티가 함께 처리한다.
                    item.resetToStart(dueAfter(now, INTERVAL_DAYS[0]));
                } else {
                    // 학습 중에 틀림 → 한 칸만 강등(2026-09-05). 30일 칸까지 올라간 문제를 한 번
                    // 미끄러졌다고 맨 아래로 떨어뜨리면 다시 55일이라, 사다리를 오를 의욕이 꺾인다.
                    // 다음 복습은 강등된 칸의 간격이 아니라 다음 학습일이다 — 방금 모른다고
                    // 확인된 문제를 14일 뒤에 보자는 건 앞뒤가 안 맞는다.
                    item.demote(Math.max(0, item.getStage() - 1), dueAfter(now, INTERVAL_DAYS[0]));
                }
            }
            return;
        }

        // 정답인데 사다리에 없다? → 틀린 적 없는 문제 = 복습할 이유가 없다. 아무것도 안 만든다.
        found.ifPresent(item -> {
            if (item.getStatus() != ReviewStatus.LEARNING) {
                // 졸업생이 또 맞힘. 재확인 예정일이 지난 뒤였다면 "아직 기억한다"가 확인된
                // 것이므로 다음 재확인만 미룬다. 예정일 전이었다면 아무 일도 없다 — 학습 중
                // 항목의 조기 정답을 무시하는 것과 같은 규칙이다.
                if (!now.isBefore(item.getNextReviewAt())) {
                    item.recheckPassed(dueAfter(now, GRADUATION_RECHECK_DAYS));
                }
                return;
            }
            if (now.isBefore(item.getNextReviewAt())) {
                // 아직 복습할 때가 아니다 → 사다리를 움직이지 않는다. reviewCount도 올리지 않는데,
                // 그 값의 뜻이 "졸업까지 몇 번 걸렸나"라서 사다리를 움직이지 않은 풀이를 세면
                // 통계가 흐려지기 때문이다(졸업 후 풀이를 안 세는 것과 같은 이유).
                return;
            }
            int nextStage = item.getStage() + 1;
            if (nextStage >= INTERVAL_DAYS.length) {
                // 마지막 칸에서 정답 → 졸업 🎓. 재확인 예정일을 함께 심어 둬서 졸업이
                // 영구 퇴장이 되지 않게 한다(2026-09-05).
                item.graduate(dueAfter(now, GRADUATION_RECHECK_DAYS));
            } else {
                // 승급 — 다음 복습은 "승급 후 칸"의 간격만큼 뒤(칸이 오를수록 멀어진다).
                item.promote(nextStage, dueAfter(now, INTERVAL_DAYS[nextStage]));
            }
        });
        // 변경 감지(dirty checking)로 UPDATE — MANDATORY로 합류한 submit 트랜잭션이 커밋할 때 반영된다.
    }

    /**
     * 오늘의 복습 — 복습 예정 시각이 지난 LEARNING 항목을 오래 밀린 순으로(docs/10).
     * 빈 목록은 에러가 아니라 정상("오늘 복습할 게 없음").
     *
     * <p>{@code @Transactional(readOnly = true)}: open-in-view=false라 LAZY 접근(객관식 보기)이
     * 트랜잭션 안에서만 가능하므로 DTO 조립까지 경계 안에서 끝낸다(퀴즈/오답노트와 동일).
     * 보기 로딩의 N+1은 default_batch_fetch_size로 완화.
     */
    @Transactional(readOnly = true)
    public PageResponse<ReviewTodayItem> getTodayReviews(Long userId, Pageable pageable) {
        Page<ReviewItem> page = reviewItemRepository.findDue(userId, LocalDateTime.now(), clamp(pageable));
        return PageResponse.from(page.map(
                r -> ReviewTodayItem.from(r, domainCatalog.displayName(r.getProblem().getDomain()))));
    }

    /**
     * 내 복습 현황(졸업 포함) — 진척 확인용.
     *
     * <p><b>{@code problemIds}가 있으면 그 문제들만</b> 돌려준다 — 오답노트가 복습 단계 배지를
     * 그릴 때 쓰는 경로다(2026-08-20 신설). 그전에는 배지 하나를 그리려고 오답노트가
     * <b>내 복습 현황 전체를 50개씩 최대 20페이지 순차로</b> 받아 갔다. 화면에 필요한 것은
     * 지금 페이지에 보이는 문제 20개의 단계뿐인데 1,000개를 다 받은 셈이라, 문제를 풀수록
     * 오답노트가 먼저 느려졌다(docs/IMPROVEMENTS.md 2026-08-20 시점 점검).
     *
     * <p>필터가 있을 때 <b>{@code status}는 무시한다</b>. 둘을 겹쳐 받으면 "이 문제들 중
     * 학습 중인 것만"이라는 조합이 생기는데, 부르는 쪽(배지 그리기)은 졸업 여부와 무관하게
     * 그 문제의 현재 상태를 알아야 하므로 쓸 일이 없다. 쓰지 않을 조합을 열어 두면
     * 언젠가 누군가 그 뜻을 되짚어야 한다.
     *
     * @param status     상태 필터(선택, null이면 전체). {@code problemIds}가 있으면 쓰이지 않는다
     * @param problemIds 조회할 문제 id(선택). 개수는 {@link #MAX_SIZE}로 잘라 IN 목록이 무한정
     *                   길어지지 않게 한다 — 목록 길이가 곧 쿼리 크기라 상한이 없으면 클라이언트가
     *                   보내는 만큼 DB가 받아야 한다
     */
    @Transactional(readOnly = true)
    public PageResponse<ReviewListItem> getMyReviews(Long userId, ReviewStatus status,
                                                     List<Long> problemIds, Pageable pageable) {
        return getMyReviews(userId, status, null, null, problemIds, pageable);
    }

    /**
     * @param domain 분야. null이면 거르지 않는다
     * @param q      문제 제목·지문 검색어. problemIds를 주면 둘 다 쓰지 않는다(오답노트가 상태만 묻는 경로)
     */
    @Transactional(readOnly = true)
    public PageResponse<ReviewListItem> getMyReviews(Long userId, ReviewStatus status, DomainCode domain, String q,
                                                     List<Long> problemIds, Pageable pageable) {
        return getMyReviews(userId, status, false, domain, q, problemIds, pageable);
    }

    /**
     * @param dueOnly true면 지금 복습할 차례인 것만(오늘의 복습과 같은 조건). 복습 화면의 "오늘" 칩이 쓴다
     */
    @Transactional(readOnly = true)
    public PageResponse<ReviewListItem> getMyReviews(Long userId, ReviewStatus status, boolean dueOnly,
                                                     DomainCode domain, String q,
                                                     List<Long> problemIds, Pageable pageable) {
        // due 판정 기준 시각은 페이지 전체에 하나 — 항목마다 now()를 부르면 기준이 미세하게 갈린다.
        LocalDateTime now = LocalDateTime.now();
        Page<ReviewItem> page = (problemIds == null || problemIds.isEmpty())
                ? reviewItemRepository.findAllOfUser(userId, status, dueOnly ? now : null,
                        domain, SearchKeyword.likePattern(q), clamp(pageable))
                : reviewItemRepository.findAllOfUserByProblemIds(userId, capIds(problemIds), clamp(pageable));
        return PageResponse.from(page.map(
                r -> ReviewListItem.from(r, now, domainCatalog.displayName(r.getProblem().getDomain()))));
    }

    /**
     * IN 목록 길이 상한. 넘치면 앞에서부터 자른다 — 에러 대신 조용히 맞추는 것은
     * {@link #clamp}와 같은 판단이고, 이 값을 쓰는 화면(오답노트 한 페이지 20건)이
     * 상한에 닿을 일이 애초에 없어 잘려서 곤란해지는 경우가 없다.
     */
    private List<Long> capIds(List<Long> problemIds) {
        return problemIds.size() > MAX_SIZE ? problemIds.subList(0, MAX_SIZE) : problemIds;
    }

    /**
     * size 상한(50) 보정 — 초과 요청은 에러 대신 조용히 경계값으로 맞춘다(QuizService와 같은
     * 트레이드오프: 명시성 ↓, 편의성 ↑). 전역 max-page-size(100)보다 좁은 스펙이라 여기서 한 번 더 자른다.
     */
    private Pageable clamp(Pageable pageable) {
        return pageable.getPageSize() > MAX_SIZE
                ? PageRequest.of(pageable.getPageNumber(), MAX_SIZE)
                : pageable;
    }
}
