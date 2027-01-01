package project.study.study_project.llm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.support.TopicBrief;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 개념 문서 <b>주제 범위</b> 한 줄 — {@code topic_queue} 테이블(V10·V11)과 대응.
 *
 * <p><b>한 줄은 "Spring", "Java" 같은 범위다</b>(한 편짜리 주제가 아니다, V11). 배치는 문서일마다
 * 범위 하나를 골라 <b>그 안에서</b> 세부 주제를 정해 문서를 쓴다. 그러니 이 줄은 쓴다고
 * 없어지지 않는다 — 우물처럼 계속 퍼 올린다.
 *
 * <p><b>이 줄의 일생</b>: 관리자 화면에서 태어나 → {@code generated/_topics.json}으로 내보내지고
 * → 배치가 이 범위로 문서를 만든 뒤 파일에 날짜와 편수를 적고 → 앱이 켜질 때 그 값이 여기로
 * 돌아온다({@code TopicQueueSyncRunner}). 즉 <b>DB가 원본이고 파일은 사본</b>인데,
 * 사본에만 생기는 정보(언제·몇 번 쓰였나)가 있어 되돌아오는 길이 필요하다.
 *
 * <p><b>{@link #lastUsedAt}이 다음 차례를 정한다.</b> 규칙은 "아직 안 쓴 범위 먼저, 그다음은
 * 가장 오래 안 쓴 범위". 그래서 새로 넣은 범위가 곧바로 차례를 받고, 여러 범위가 골고루 돈다.
 * 순서값({@link #sortOrder})은 그 둘이 같을 때의 기준이다 — 처음 여러 개를 넣었을 때는
 * 전부 "안 쓴 범위"라 사람이 정한 순서가 그대로 지켜진다.
 *
 * <p><b>{@link #usedCount}는 우물이 마르는 것을 알아채기 위한 숫자다.</b> Spring으로 스무 편을
 * 쓰면 남는 주제가 억지스러워지는데, 문서는 계속 나오므로 <b>실패가 조용하다</b>.
 * 화면에 편수가 보여야 범위를 갈아 끼울 판단을 한다.
 *
 * <p><b>setter를 열지 않는 이유</b>는 다른 엔티티와 같다. 특히 {@link #recordUse(LocalDate, Integer)}는
 * <b>같은 내용으로 다시 불러도 아무 일도 하지 않는다</b> — 이 메서드는 사람이 누르는 버튼이
 * 아니라 파일을 훑는 동기화가 부르는 것이라, 같은 파일을 두 번 읽는 일이 정상적으로 일어난다
 * (앱을 두 번 켜면 그렇다). 여기서 편수를 무조건 올리면 <b>켤 때마다 숫자가 불어난다</b>.
 */
@Entity
@Table(name = "topic_queue")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TopicQueueItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private DomainCode domain;

    @Column(nullable = false, length = 200)
    private String topic;

    @Column(length = 500)
    private String memo;

    /** 대기열 순서. 작을수록 먼저 쓴다. 값이 겹쳐도 정렬만 흔들릴 뿐이라 UNIQUE는 없다(V10). */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /**
     * 무엇의 주제인가(V40). 개념 문서 주제와 자바 코드 문제 주제는 같은 표에 살지만
     * 차례·순서·내보내는 파일이 따로다. 한 번 정하면 바꾸지 않는다 — 바꾸면 그 주제의 사용 기록이
     * 다른 배치의 차례 계산에 끼어든다.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TopicKind kind = TopicKind.CONCEPT;

    /** 이 범위로 마지막으로 문서를 만든 날. {@code null}이면 아직 한 번도 안 썼다(다음 차례 1순위). */
    @Column(name = "last_used_at")
    private LocalDate lastUsedAt;

    /** 이 범위로 만든 문서 편수. 우물이 말라 가는 것을 알아채는 유일한 신호다. */
    @Column(name = "used_count", nullable = false)
    private int usedCount;

    /**
     * 사용 기록을 초기화한 날(V46). 사용 기록 파일은 배치만 써서 앱이 지울 수 없다.
     * 그래서 이 날을 남기고, 이 날까지의 기록은 다시 받아들이지 않는다.
     */
    @Column(name = "usage_reset_at")
    private LocalDate usageResetAt;

    /**
     * 입문편 「글의 주제」 상자 본문(V48). 사람이 쓰고, 생성은 고치지 않고 그대로 싣는다.
     * 인용 기호 없이 문단만 담는다. {@code null}이면 아직 안 썼다.
     */
    @Column(name = "beginner_topic_box", columnDefinition = "TEXT")
    private String beginnerTopicBox;

    /** 심화편 「글의 주제」 상자 본문(V48). 입문편과 각도가 달라 따로 쓴다. */
    @Column(name = "advanced_topic_box", columnDefinition = "TEXT")
    private String advancedTopicBox;

    /** 개념편 「글의 주제」 상자 본문(V59). 선택이다 — {@code null}이면 개념편 없이 두 편만 만든다. */
    @Column(name = "concept_topic_box", columnDefinition = "TEXT")
    private String conceptTopicBox;

    /** 개념편을 만들지 않는다(V68). 상자를 써 두었어도 배치가 개념편을 건너뛴다. */
    @Column(name = "skip_concept", nullable = false)
    private boolean skipConcept;

    /** 심화편을 만들지 않는다(V68). 입문편 상자만 있으면 배치가 꺼내고, 고급 문제일은 건너뛴다. */
    @Column(name = "skip_advanced", nullable = false)
    private boolean skipAdvanced;

    /** 입문편 코드 예제 최대 개수(V69). {@code null}이면 프롬프트 기본을 따른다. */
    @Column(name = "beginner_code_examples")
    private Integer beginnerCodeExamples;

    /** 문서가 나온 다음 날 입문편을 근거로 자바 코드 문제도 낸다(V70). 개념 주제에만 뜻이 있다. */
    @Column(name = "code_problems", nullable = false)
    private boolean codeProblems;

    /** 노선도 역 이름(V54). {@code null}이면 주제 문장을 줄여 쓴다. */
    @Column(name = "short_name", length = 20)
    private String shortName;

    /** 이어지는 주제 후보를 마지막으로 확인한 때(V54). {@code null}이면 아직 확인하지 않았다. */
    @Column(name = "link_checked_at")
    private LocalDateTime linkCheckedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private TopicQueueItem(TopicKind kind, DomainCode domain, String topic, String memo, int sortOrder,
                           LocalDate lastUsedAt, int usedCount) {
        this.kind = kind == null ? TopicKind.CONCEPT : kind;
        this.domain = domain;
        this.topic = topic;
        this.memo = memo;
        this.sortOrder = sortOrder;
        this.lastUsedAt = lastUsedAt;
        this.usedCount = usedCount;
    }

    /** 관리자 화면에서 새로 추가하는 범위 — 아직 한 번도 안 쓴 상태로 태어난다. */
    public static TopicQueueItem fresh(DomainCode domain, String topic, String memo, int sortOrder) {
        return fresh(TopicKind.CONCEPT, domain, topic, memo, sortOrder);
    }

    public static TopicQueueItem fresh(TopicKind kind, DomainCode domain, String topic, String memo, int sortOrder) {
        return new TopicQueueItem(kind, domain, topic, memo, sortOrder, null, 0);
    }

    /**
     * 파일에 손으로 적어 둔 줄을 그대로 들여올 때 쓴다({@code TopicQueueSyncRunner}).
     *
     * <p>사용 기록까지 받는 이유: 파일에는 이미 몇 번 쓴 범위가 남아 있을 수 있다(배치가 적고
     * 아직 앱을 안 켠 상태). 기록을 버리고 새것처럼 들여오면 <b>그 범위가 곧바로 다음 차례가
     * 되어</b> 순환이 한쪽으로 쏠린다.
     */
    public static TopicQueueItem imported(DomainCode domain, String topic, String memo,
                                          int sortOrder, LocalDate lastUsedAt, int usedCount) {
        return imported(TopicKind.CONCEPT, domain, topic, memo, sortOrder, lastUsedAt, usedCount);
    }

    public static TopicQueueItem imported(TopicKind kind, DomainCode domain, String topic, String memo,
                                          int sortOrder, LocalDate lastUsedAt, int usedCount) {
        return new TopicQueueItem(kind, domain, topic, memo, sortOrder, lastUsedAt, usedCount);
    }

    /** 아직 한 번도 안 쓴 범위인가 — 다음 차례를 정할 때 이쪽이 먼저다. */
    public boolean isNeverUsed() {
        return lastUsedAt == null;
    }

    /**
     * 배치가 남긴 사용 기록을 반영한다 — <b>같은 값을 다시 받으면 아무 일도 하지 않는다</b>.
     *
     * <p>같은 파일을 여러 번 읽는 것이 정상 경로라서 그렇다. 부팅할 때마다 파일 전체를 훑는데,
     * 두 번째 부팅부터는 이미 반영된 기록만 다시 보게 된다. 여기서 편수를 무조건 올리면
     * <b>앱을 켤 때마다 숫자가 불어나</b> "우물이 말랐나"를 판단하는 근거가 망가진다.
     *
     * <p>판단 기준은 <b>날짜</b>다: 파일 쪽이 더 최근일 때만 받아들인다. 편수는 그때 함께 온
     * 값으로 맞춘다(배치가 DB 값에 1을 더해 적어 보낸 것이라 늘 이쪽이 크거나 같다).
     *
     * @param count 파일에 적힌 편수. {@code null}이면(옛 파일) 지금 값에 1을 더한다
     */
    public void recordUse(LocalDate date, Integer count) {
        if (date == null || (lastUsedAt != null && !date.isAfter(lastUsedAt))) {
            return;
        }
        // 초기화한 날까지의 기록은 초기화로 지운 기록이다
        if (usageResetAt != null && !date.isAfter(usageResetAt)) {
            return;
        }
        this.lastUsedAt = date;
        this.usedCount = count != null ? Math.max(count, usedCount) : usedCount + 1;
    }

    /**
     * 사용 기록을 지워 <b>아직 안 쓴 범위</b>로 되돌린다 — 2026-09-05 신설.
     *
     * <p><b>왜 필요한가.</b> 기록은 배치가 <b>문서를 만들기로 정한 시점</b>에 찍힌다. 그 뒤에
     * 문서가 검수에서 거절되거나 코퍼스를 다시 세우면서 지워지면, 실제로는 아무것도 없는데
     * 기록만 남는다. 실물이 그랬다 — {@code 기본키와 외래키} 범위에 2026-09-07 사용 기록이
     * 있는데 그 날짜의 문서 파일도, 문서 스냅샷의 항목도, 거절 기록도 없었다.
     *
     * <p>그 상태가 특히 나쁜 이유는 <b>차례가 영원히 안 돌아온다</b>는 것이다. 다음 차례 규칙이
     * "안 쓴 것 먼저, 그다음 가장 오래 안 쓴 것"이라, 안 쓴 범위가 수십 개 남아 있는 동안
     * 한 번 찍힌 범위는 계속 뒤로 밀린다. 지금 대기열 67줄 중 63줄이 안 쓴 상태다.
     *
     * <p><b>왜 {@link #recordUse}로는 못 되돌리나.</b> 그쪽은 날짜를 <b>앞으로만</b> 옮긴다
     * (같은 파일을 두 번 읽어도 편수가 안 불어나게 하려는 장치다). 그래서 파일의 값을 지우고
     * 동기화해도 DB는 그대로다 — 되돌리는 문은 따로 열어야 한다.
     *
     * <p><b>편수도 함께 0으로 돌린다.</b> 날짜만 지우면 "한 번도 안 썼는데 1편"이라는 앞뒤가
     * 안 맞는 줄이 남고, 화면은 그 숫자를 그대로 보여 준다. 되돌린다면 끝까지 되돌린다.
     */
    public void clearUsage() {
        clearUsage(LocalDate.now(java.time.ZoneId.of("Asia/Seoul")));
    }

    /** @param today 초기화한 날. 이 날까지의 사용 기록은 파일에 남아 있어도 다시 받지 않는다 */
    public void clearUsage(LocalDate today) {
        this.lastUsedAt = null;
        this.usedCount = 0;
        this.usageResetAt = today;
    }

    /** 순서 바꾸기 — 두 행의 값을 맞바꾸는 방식이라 서비스가 짝지어 호출한다. */
    public void changeOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    /**
     * 분야·주제·메모를 고친다 — 2026-09-14 신설. <b>사용 기록과 순서는 건드리지 않는다.</b>
     *
     * <p><b>이 메서드가 없어서 생기던 일.</b> 지금까지 제목을 고치는 길은 삭제 후 재등록뿐이었다.
     * 그러면 {@code lastUsedAt}과 {@code usedCount}가 날아가 <b>아직 안 쓴 범위</b>로 되살아나는데,
     * 다음 차례 규칙이 "안 쓴 것 먼저"라 그 줄이 곧바로 차례를 가져간다. 제목만 다듬으려다
     * 순환 순서가 통째로 흔들리는 것이다 — {@link #clearUsage}가 <b>일부러</b> 하는 일을
     * 실수로 하게 되는 셈이다. 고치는 문을 따로 열어야 하는 이유가 이것이다.
     *
     * <p><b>왜 분야까지 여는가.</b> 분야를 바꾸면 이 범위로 만들 문서의 분야가 바뀌고, 그 문서를
     * 근거로 삼는 사흘치 문제의 분야까지 따라 바뀐다({@code AdminTopicQueueRequest} 주석의
     * "어긋나면 나흘이 통째로 엉킨다"). 위험한 값인 것은 맞다. 그래도 막지 않는 이유는,
     * 막으면 분야를 잘못 고른 줄을 고칠 방법이 <b>다시 삭제 후 재등록</b>밖에 없어서다.
     * 이 메서드가 없애려던 바로 그 길로 되돌아간다. 경고는 화면이 맡는다.
     *
     * <p>{@code sortOrder}를 인자로 받지 않는 것도 같은 원칙이다 — 순서는 {@link #changeOrder}의
     * 몫이고, 한 메서드가 두 가지 일을 하면 부르는 쪽이 의도를 못 드러낸다.
     */
    public void edit(DomainCode domain, String topic, String memo) {
        // 이어지는 주제를 고를 때 보는 값이 바뀌었을 때만 다시 확인하게 한다. 「그림」·「실물」만 고친 것은 상관없다
        if (!Objects.equals(this.domain, domain) || !Objects.equals(this.topic, topic)
                || !linkBasis(this.memo).equals(linkBasis(memo))) {
            this.linkCheckedAt = null;
        }
        // 역 이름을 고치는 화면이 없다. 남겨 두면 주제가 바뀌어도 노선도에 옛 이름이 나온다
        if (!Objects.equals(this.topic, topic)) {
            this.shortName = null;
        }
        this.domain = domain;
        this.topic = topic;
        this.memo = memo;
    }

    /** 메모에서 이어지는 주제를 고를 때 보는 두 칸. 지시 형식이 아닌 메모는 빈 목록이다. */
    private static List<String> linkBasis(String memo) {
        TopicBrief brief = TopicBrief.parse(memo);
        return brief == null ? List.of()
                : List.of(Objects.toString(brief.concepts(), ""), Objects.toString(brief.outOfScope(), ""));
    }

    /** 이어지는 주제 후보를 확인했다고 남긴다. 후보가 없어도 남겨야 다음에 또 묻지 않는다. */
    public void markLinkChecked(LocalDateTime at) {
        this.linkCheckedAt = at;
    }

    /**
     * 두 편의 「글의 주제」 상자를 고친다. 사용 기록과 순서는 건드리지 않는다.
     * 줄바꿈을 LF로 맞추고 앞뒤 공백을 걷는다 — 생성 결과와 글자 그대로 비교하는 값이라서다.
     */
    public void editTopicBoxes(String beginner, String advanced) {
        this.beginnerTopicBox = normalizeBox(beginner);
        this.advancedTopicBox = normalizeBox(advanced);
    }

    /** 개념편 상자를 고친다(V59). 빈 글은 "안 씀"으로 저장한다. */
    public void editConceptTopicBox(String concept) {
        this.conceptTopicBox = normalizeBox(concept);
    }

    /** 만들 편을 고른다(V68). 입문편은 늘 만들어 칸이 없다. */
    public void editEditions(boolean skipConcept, boolean skipAdvanced) {
        this.skipConcept = skipConcept;
        this.skipAdvanced = skipAdvanced;
    }

    /** 입문편 코드 예제 개수를 정한다(V69). {@code null}이면 기본으로 돌린다. */
    public void editBeginnerCodeExamples(Integer count) {
        this.beginnerCodeExamples = count;
    }

    /** 자바 코드 문제도 낼지 정한다(V70). */
    public void editCodeProblems(boolean codeProblems) {
        this.codeProblems = codeProblems;
    }

    /** 만들 편의 상자가 다 있는가 — 없으면 배치가 이 주제를 건너뛴다. 개념편은 선택이라 보지 않는다. */
    public boolean hasTopicBoxes() {
        return beginnerTopicBox != null && (skipAdvanced || advancedTopicBox != null);
    }

    static String normalizeBox(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').strip();
        // 문단 사이 빈 줄은 하나로 — 상자 안에서 빈 줄 둘은 "> " 빈 줄 둘이 되어 칸이 벌어진다
        text = text.replaceAll("\n[ \t]*\n(?:[ \t]*\n)+", "\n\n");
        return text.isEmpty() ? null : text;
    }
}
