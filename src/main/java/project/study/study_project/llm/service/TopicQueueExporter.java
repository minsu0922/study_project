package project.study.study_project.llm.service;

import project.study.study_project.global.event.ReviewCompleted;
import project.study.study_project.llm.support.FileFormats;
import tools.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.domain.TopicQueueItem;
import project.study.study_project.llm.dto.TopicQueueFile;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.llm.support.TopicQueue;

import java.util.List;

/**
 * 주제 대기열을 {@code generated/_topics.json}으로 내보낸다 — DB를 클라우드 배치까지 나르는 다리.
 *
 * <p><b>전부 내보낸다</b>(V11에서 바뀐 점). 주제 범위는 소진되지 않고 순환하므로, 다음 차례를
 * 정하려면 배치가 <b>모든 범위와 각각의 마지막 사용일</b>을 봐야 한다. 대기 중인 것만
 * 내보내던 옛 방식으로는 순환 자체가 성립하지 않는다.
 *
 * <p><b>id를 함께 싣는 것이 이 파일의 핵심</b>이다. 배치는 그 줄에 사용 날짜만 찍고 id는 그대로
 * 두므로, 앱이 켜질 때 어느 DB 행의 이야기인지 정확히 짚을 수 있다({@link TopicQueueService#syncFrom}).
 * id 없이 주제 글자로 짝지으면 화면에서 오타를 고친 순간 짝이 끊긴다.
 *
 * <p>파일을 언제 쓰고 언제 안 쓰는지 같은 공통 규칙은 {@link SnapshotExporter}에 있다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "llm.import.enabled", havingValue = "true", matchIfMissing = true)
/*
 * 동기화(TopicQueueSyncRunner, @Order(5))보다 <b>뒤</b>에 돌아야 한다.
 * 순서가 뒤집히면 파일에 남아 있던 사용 표시를 DB에 반영하기도 전에 그 줄을 지운 파일을
 * 새로 써 버려, 배치가 이미 쓴 주제를 다음 주기에 또 쓴다.
 * (기존 내보내기들이 20·30·40을 쓰고 있어 그 뒤인 50에 둔다.)
 */
@Order(50)
public class TopicQueueExporter extends SnapshotExporter {

    /** 배치({@code DraftGeneratorCli})와 같은 파일을 가리킨다 — 이름이 두 곳에 적히지 않게 상수를 빌려 쓴다. */
    static final String FILE_NAME = TopicQueue.FILE_NAME;

    private static final String NOTE =
            "관리자 화면의 '주제 범위' 탭에서 내보낸 파일입니다. 배치가 문서일마다 범위 하나를 골라 "
                    + "그 안에서 세부 주제를 정해 문서를 씁니다. 다음 차례는 '아직 안 쓴 범위 먼저, "
                    + "그다음은 가장 오래 안 쓴 범위'로 정해지고, 줄은 없어지지 않습니다. "
                    + "이 파일은 앱만 씁니다. 사용일·횟수는 배치가 _topic-usage.json에 따로 적고, 관리 화면에서 볼 수 있습니다. "
                    + "usageResetAt은 관리 화면에서 사용 기록을 초기화한 날입니다. "
                    + "beginnerTopicBox·advancedTopicBox는 사람이 쓴 「글의 주제」로, 둘 다 있어야 배치가 그 범위를 꺼냅니다. conceptTopicBox(개념편)는 선택이고, 있으면 개념편도 만듭니다. "
                    + "skipConcept·skipAdvanced가 true인 줄은 그 편을 만들지 않습니다. 심화편을 빼면 입문편 상자만 있어도 꺼냅니다. "
                    + "beginnerCodeExamples는 입문편 코드 예제 최대 개수이고, 없으면 기본 규칙을 따릅니다. "
                    + "codeProblems가 true인 줄은 문서가 나온 다음 날 입문편을 근거로 자바 코드 문제도 냅니다. "
                    + "id는 DB 행 번호이니 지우지 마세요 — 지우면 같은 범위가 한 벌 더 생깁니다. "
                    + "id 없이 손으로 적어 넣은 줄은 다음 기동에 DB로 흡수됩니다. "
                    + "이 파일이 갱신되면 커밋해야 다음 배치부터 반영됩니다.";

    private final TopicQueueItemRepository repository;

    public TopicQueueExporter(TopicQueueItemRepository repository, ObjectMapper objectMapper) {
        super(objectMapper);
        this.repository = repository;
    }

    @Override
    protected String fileName() {
        return FILE_NAME;
    }

    @Override
    protected String label() {
        return "주제 범위";
    }

    @Override
    protected FileFormats.Kind formatKind() {
        return FileFormats.Kind.TOPIC_QUEUE;
    }

    /**
     * <p>범위가 하나도 없는데 파일도 없으면 만들지 않는다 — 배치는 파일이 없으면 자동 선택으로
     * 돌기 때문에, 빈 파일을 두면 커밋할 것도 없이 혼란만 준다. 파일이 이미 있다면 빈 목록으로라도
     * 갱신해야 화면에서 전부 지운 것이 배치에 전달된다(지문 스냅샷과 같은 판단).
     *
     * <p><b>사용 기록도 비교에 포함된다.</b> 배치가 날짜를 적어 둔 파일은 DB 상태와 달라지므로,
     * 동기화가 DB에 반영한 뒤 여기서 자연히 다시 쓰인다(그때는 내용이 같아져 파일이 안정된다).
     */
    @Override
    protected Snapshot build(boolean fileExists) {
        // 코드 문제 주제는 싣지 않는다 — 그쪽은 CodeTopicQueueExporter가 다른 파일로 낸다
        List<TopicQueueFile.Entry> entries = repository.findAllByKindOrderBySortOrderAsc(TopicKind.CONCEPT).stream()
                .map(TopicQueueExporter::toEntry)
                .toList();

        if (entries.isEmpty() && !fileExists) {
            return null;
        }
        return new Snapshot(new TopicQueueFile(NOTE, entries), entries.size() + "건");
    }

    /**
     * 대기열이 바뀌면 <b>커밋된 뒤</b> 다시 내보낸다.
     *
     * <p>{@code AFTER_COMMIT}인 이유는 {@link ReviewCompleted} 주석 그대로다 — 커밋 전에 쓰면
     * 아직 DB에 없는 상태가 파일에 남고, 롤백되면 <b>일어나지 않은 추가가 파일에 남는다</b>.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTopicQueueChanged(TopicQueueChanged event) {
        exportQuietly("대기열 변경은 정상 처리됨");
    }

    /**
     * 엔티티 → 파일 한 줄.
     *
     * <p>편수가 0이면 칸 자체를 빼서 내보낸다({@code null}). 아직 안 쓴 범위에 {@code "usedCount": 0}이
     * 붙어 있으면 사람이 손으로 고칠 때 <b>고쳐도 되는 값처럼</b> 보인다 — 이 파일에서 사람 몫은
     * 범위·분야·메모뿐이다. 안 쓴 범위는 {@code lastUsedAt}도 함께 비어 한눈에 구분된다.
     */
    static TopicQueueFile.Entry toEntry(TopicQueueItem item) {
        return new TopicQueueFile.Entry(
                item.getId(), item.getDomain().value(), item.getTopic(), item.getMemo(),
                // 사용일·횟수는 싣지 않는다. 배치가 _topic-usage.json에 적고, 여기 실으면 배치가 주제를 쓸 때마다
                // 이 파일이 바뀌어 "보낼 변경"이 매일 뜬다(REVIEW 2026-11-01 순위 5, 8장)
                null, null,
                item.getUsageResetAt() == null ? null : item.getUsageResetAt().toString(),
                item.getBeginnerTopicBox(), item.getAdvancedTopicBox(), item.getConceptTopicBox(),
                // 끈 편만 적는다. 세 편 다 만드는 줄까지 false를 붙이면 110줄이 모두 바뀐다
                item.isSkipConcept() ? Boolean.TRUE : null, item.isSkipAdvanced() ? Boolean.TRUE : null,
                item.getBeginnerCodeExamples(), item.isCodeProblems() ? Boolean.TRUE : null);
    }
}
