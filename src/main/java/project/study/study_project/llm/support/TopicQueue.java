package project.study.study_project.llm.support;

import tools.jackson.databind.ObjectMapper;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.dto.TopicQueueFile;
import project.study.study_project.llm.dto.TopicUsageFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 주제 범위 대기열 — {@code generated/_topics.json}을 읽고, 다음 범위를 고르고, 사용 기록을 적는다.
 *
 * <p><b>왜 생겼나(2026-08-19, 사용자 요청).</b> 배치가 분야만 던지니 분야 전체를 개괄하는 문서가
 * 나왔다. "오늘은 스프링 트랜잭션 쪽을 파고 싶다"를 배치에 전달할 통로가 없었다 —
 * 있는 것은 워크플로 수동 실행의 {@code topic} 입력뿐이라 <b>매일 아침 사람이 버튼을 눌러야</b>
 * 했다. 예약 실행이 스스로 읽을 수 있는 자리가 필요했고, 그게 이 파일이다.
 *
 * <h2>한 줄은 "범위"다 — 쓴다고 없어지지 않는다(V11)</h2>
 *
 * <p>처음에는 한 줄이 문서 한 편이었다(티켓). 그런데 사용자가 원한 것은 "java, spring 같은
 * 세분화 주제"였고, 그건 한 편짜리가 아니라 <b>범위</b>다. 그래서 줄을 소진하지 않고
 * 사용 기록만 적는다 — 다음 차례가 오면 같은 범위에서 <b>다른</b> 세부 주제를 캔다
 * (이미 쓴 제목은 프롬프트의 중복 회피 목록이 막는다).
 *
 * <p><b>다음 차례 규칙: 안 쓴 범위 먼저 → 가장 오래 안 쓴 범위 → 적어 둔 순서.</b>
 * 새로 넣은 범위가 곧바로 차례를 받고, 여러 범위가 골고루 돈다. "맨 위부터 차례로 돌기"도
 * 검토했지만 버렸다 — 그러면 새 범위를 맨 뒤에 추가했을 때 한 바퀴를 기다려야 한다.
 *
 * <p><b>왜 손으로 관리하는 목록을 이제 와서 받아들였나.</b> {@code ClaudeDocumentGenerator}의
 * 주석에는 "큐레이션 목록은 결국 갱신되지 않는다"며 버린 기록이 남아 있다. 그 판단은 지금도
 * 옳지만 겨냥한 것이 달랐다 — 그때 버린 것은 <b>분야마다 수십 개를 미리 채워 두는 카탈로그</b>다.
 * 여기 있는 것은 대기열이라 두어 개만 있어도 동작하고, <b>비면 예전처럼 모델이 자동 선택</b>한다.
 * 즉 갱신을 게을리해도 파이프라인이 멈추지 않는다 — 그것이 카탈로그와 갈리는 지점이다.
 *
 * <p><b>왜 클래스로 뺐나.</b> {@code DraftGeneratorCli}에 열 줄 더 넣는 것으로도 되지만,
 * 그 파일은 이미 1,000줄이고 "읽기 → 고르기 → 되쓰기"는 파일 시스템을 타는 로직이라
 * <b>테스트로 못 박을 값어치</b>가 있다. 특히 되쓰기는 틀려도 조용하다 — 사용 표시가 안 되면
 * 같은 주제로 문서가 또 나오고, 그건 며칠 뒤에야 눈에 띈다.
 *
 * <p><b>실패해도 예외를 던지지 않는다.</b> 이 파일은 사람이 손으로 고치는 파일이라 언제든
 * 깨질 수 있는데, 쉼표 하나 때문에 그날 문서 생성이 통째로 실패하면 안 된다. 못 읽으면
 * "대기열이 비었다"로 보고 자동 선택으로 흘려보내되, <b>왜 못 읽었는지는 크게 알린다</b>
 * ({@link #problems()}) — 조용히 무시하면 대기열을 채워 놓고도 안 쓰이는 상태를 모른다.
 */
public final class TopicQueue {

    /** 대기열 파일 이름. 언더스코어로 시작하는 것은 배치 결과 파일과 구분하는 저장소 관례다. */
    public static final String FILE_NAME = "_topics.json";

    /** 자바 코드 문제 주제 파일. 형식은 {@link #FILE_NAME}과 같고 담는 주제만 다르다. */
    public static final String CODE_FILE_NAME = "_code-topics.json";

    /** 개념 주제 사용 기록 파일. 배치만 쓴다 */
    public static final String USAGE_FILE_NAME = "_topic-usage.json";

    /** 코드 주제 사용 기록 파일. 배치만 쓴다 */
    public static final String CODE_USAGE_FILE_NAME = "_code-topic-usage.json";

    private static final String USAGE_NOTE =
            "배치가 주제를 쓸 때마다 마지막 사용일과 횟수를 적는 파일입니다. 앱은 이 파일을 쓰지 않고, "
                    + "기동할 때 읽어 관리 화면에 반영합니다. 대기열 파일(_topics.json·_code-topics.json)은 앱만 씁니다. "
                    + "둘이 한 파일을 쓰면 '배치로 보내기'가 충돌하기 때문입니다. 관리 화면에서 사용 기록을 초기화하면 "
                    + "대기열 파일에 초기화한 날(usageResetAt)이 실리고, 그날까지의 기록은 무시합니다.";

    private static final ObjectMapper MAPPER = JsonMappers.STRICT;

    private final TopicQueueFile file;

    /** 읽어 온 파일의 이름. 사용 표시를 같은 파일에 되쓴다 — 개념 주제와 코드 주제는 파일이 다르다. */
    private final String fileName;

    /** 읽는 동안 건너뛴 항목의 사유. 사람이 읽는 문장이다(요약 화면에 그대로 실린다). */
    private final List<String> problems;

    /** 사용 기록 파일에서 읽은 줄. {@link #markUsed}가 이 목록을 고쳐 사용 기록 파일만 다시 쓴다 */
    private final List<TopicUsageFile.Usage> usage = new ArrayList<>();

    /** 대기열 파일 이름 → 사용 기록 파일 이름. 대기열은 앱만, 사용 기록은 배치만 쓴다(docs/28 8장) */
    public static String usageFileOf(String fileName) {
        return CODE_FILE_NAME.equals(fileName) ? CODE_USAGE_FILE_NAME : USAGE_FILE_NAME;
    }

    private static List<TopicUsageFile.Usage> readUsage(Path dir, String fileName, List<String> problems) {
        Path path = dir.resolve(usageFileOf(fileName));
        if (!Files.exists(path)) {
            return List.of();
        }
        try {
            TopicUsageFile parsed = FileFormats.read(MAPPER, path, FileFormats.Kind.TOPIC_USAGE, TopicUsageFile.class);
            return parsed.usage() == null ? List.of() : parsed.usage().stream().filter(java.util.Objects::nonNull).toList();
        } catch (Exception e) {
            // 사용 기록을 못 읽어도 대기열은 쓴다. 최악은 같은 주제가 한 번 더 걸리는 것이라 눈에 보인다
            problems.add("`" + usageFileOf(fileName) + "`을 읽지 못해 사용 기록 없이 고릅니다(JSON 형식 확인): " + e.getMessage());
            return List.of();
        }
    }

    private static TopicUsageFile.Usage findUsage(List<TopicUsageFile.Usage> usage, TopicQueueFile.Entry entry) {
        return usage.stream().filter(u -> u.matches(entry.id(), entry.domain(), entry.topic())).findFirst().orElse(null);
    }

    private TopicQueue(String fileName, TopicQueueFile file, List<String> problems) {
        this.fileName = fileName;
        this.file = file;
        // 반드시 가변 목록으로 복사한다 — 사유는 읽는 시점보다 <고르는 시점>에 알게 되는 것이
        // 더 많아서(빈 주제, 잘못된 분야) next()가 여기에 덧붙인다. List.of()를 그대로 들고 있으면
        // 그 순간 UnsupportedOperationException으로 죽는다.
        this.problems = new ArrayList<>(problems);
    }

    /**
     * 꺼내 온 주제 한 건. {@code index}는 되쓸 때 어느 줄에 도장을 찍을지 가리킨다.
     * {@code memo}는 작성 지시 후보다({@link TopicBrief#parse}가 형식을 판정한다).
     * {@code id}는 대기열 줄의 id로, 손으로 적은 줄은 null이다.
     */
    public record Picked(int index, DomainCode domain, String topic, String memo,
                         String beginnerTopicBox, String advancedTopicBox, Long id, String conceptTopicBox,
                         boolean skipAdvanced, Integer beginnerCodeExamples) {

        /** 코드 예제 개수를 정하지 않은 줄(V69 전) */
        public Picked(int index, DomainCode domain, String topic, String memo,
                      String beginnerTopicBox, String advancedTopicBox, Long id, String conceptTopicBox,
                      boolean skipAdvanced) {
            this(index, domain, topic, memo, beginnerTopicBox, advancedTopicBox, id, conceptTopicBox, skipAdvanced, null);
        }

        /** 만들 편을 고르지 않은 줄(V68 전) */
        public Picked(int index, DomainCode domain, String topic, String memo,
                      String beginnerTopicBox, String advancedTopicBox, Long id, String conceptTopicBox) {
            this(index, domain, topic, memo, beginnerTopicBox, advancedTopicBox, id, conceptTopicBox, false);
        }

        /** 개념편 상자가 없는 줄(V59 전) */
        public Picked(int index, DomainCode domain, String topic, String memo,
                      String beginnerTopicBox, String advancedTopicBox, Long id) {
            this(index, domain, topic, memo, beginnerTopicBox, advancedTopicBox, id, null);
        }

        /** id를 모르는 줄 — 테스트와 코드 문제 주제가 쓴다 */
        public Picked(int index, DomainCode domain, String topic, String memo,
                      String beginnerTopicBox, String advancedTopicBox) {
            this(index, domain, topic, memo, beginnerTopicBox, advancedTopicBox, null);
        }

        /** 메모가 없는 주제 — 코드 문제 주제가 이 모양이다. */
        public Picked(int index, DomainCode domain, String topic) {
            this(index, domain, topic, null);
        }

        /** 글의 주제가 없는 주제 — 코드 문제 주제와 테스트가 쓴다. */
        public Picked(int index, DomainCode domain, String topic, String memo) {
            this(index, domain, topic, memo, null, null);
        }
    }

    /**
     * 개념 주제인데 글의 주제(V48)를 다 쓰지 않아 {@link #next}가 건너뛴 줄 수.
     * 코드 문제 대기열은 문서가 없어 늘 0이다.
     */
    public int boxlessCount() {
        if (!requiresTopicBoxes()) {
            return 0;
        }
        return (int) file.topics().stream().filter(e -> isUsable(e) && !e.hasTopicBoxes()).count();
    }

    /** 개념 문서 대기열만 글의 주제를 요구한다. 그 글이 문서 맨 앞 상자로 그대로 실린다 */
    private boolean requiresTopicBoxes() {
        return FILE_NAME.equals(fileName);
    }

    /* ── 읽기 ─────────────────────────────────────────────────── */

    /**
     * 대기열을 읽는다 — 파일이 없거나 깨져 있어도 <b>빈 대기열</b>을 돌려준다.
     *
     * <p>파일이 없는 것은 오류가 아니다. 아직 안 만들었거나, 주제를 다 쓰고 지웠을 수 있다.
     * 그 경우는 지금까지와 똑같이 모델이 주제를 고르면 된다.
     */
    public static TopicQueue read(Path dir) {
        return read(dir, FILE_NAME);
    }

    /** @param fileName {@link #FILE_NAME}(개념 문서 주제) 또는 {@link #CODE_FILE_NAME}(코드 문제 주제) */
    public static TopicQueue read(Path dir, String fileName) {
        Path path = dir.resolve(fileName);
        if (!Files.exists(path)) {
            return new TopicQueue(fileName, new TopicQueueFile(null, List.of()), List.of());
        }
        try {
            TopicQueueFile parsed = FileFormats.read(MAPPER, path, FileFormats.Kind.TOPIC_QUEUE, TopicQueueFile.class);
            List<TopicQueueFile.Entry> topics =
                    parsed.topics() == null ? List.of() : parsed.topics();
            List<String> problems = new ArrayList<>(findProblems(topics));
            List<TopicUsageFile.Usage> usage = readUsage(dir, fileName, problems);
            // 사용 기록 파일의 날짜를 줄마다 합친다. 다음 차례는 합친 날짜로 고른다
            List<TopicQueueFile.Entry> merged = topics.stream()
                    .map(e -> e == null ? null : e.mergedWith(findUsage(usage, e)))
                    .toList();
            TopicQueue queue = new TopicQueue(fileName, new TopicQueueFile(parsed.note(), merged), problems);
            queue.usage.addAll(usage);
            return queue;
        } catch (Exception e) {
            // 쉼표 하나 빠뜨린 것으로 그날 생성이 죽으면 안 된다 — 대신 사유를 남긴다
            return new TopicQueue(fileName, new TopicQueueFile(null, List.of()),
                    List.of("`" + fileName + "`을 읽지 못했습니다(JSON 형식 확인): " + e.getMessage()));
        }
    }

    /* ── 고르기 ───────────────────────────────────────────────── */

    /**
     * 다음에 쓸 범위 — <b>안 쓴 것 먼저, 그다음은 가장 오래 안 쓴 것</b>. 하나도 없으면
     * {@code null}(모델 자동 선택으로 흘려보낸다).
     *
     * <p><b>왜 이 규칙인가.</b> 범위는 소진되지 않으므로 "첫 줄부터 차례로"만으로는 부족하다 —
     * 언젠가 전부 한 번씩 쓰이고 나면 그다음 차례를 정할 근거가 필요하다. 가장 오래 안 쓴 것을
     * 고르면 여러 범위가 <b>골고루</b> 돌고, 새로 추가한 범위(안 쓴 것)가 곧바로 차례를 받는다.
     * 같은 조건이 겹치면 <b>사람이 적어 둔 순서</b>가 이긴다 — 처음 여러 개를 넣었을 때는
     * 전부 "안 쓴 범위"라 결국 위에서부터 도는 셈이라, 순서를 정해 둔 뜻이 살아 있다.
     *
     * <p><b>분야가 없거나 잘못된 항목은 건너뛴다.</b> 문서의 분야는 그 문서로 만드는 사흘치
     * 문제의 분야까지 정한다({@code alignDomainWithDocument}). 여기서 주기 분야로 대충 메우면
     * "스프링 범위인데 운영체제 칸에 들어간 문서"가 생기고, 그 상태로 나흘이 간다.
     * 건너뛴 사유는 {@link #problems()}에 쌓여 요약 화면에 뜬다 — 조용히 사라지지 않는다.
     */
    public Picked next() {
        List<TopicQueueFile.Entry> topics = file.topics();
        int best = -1;
        for (int i = 0; i < topics.size(); i++) {
            if (!isUsable(topics.get(i))) {
                continue; // 왜 건너뛰는지는 read() 시점에 이미 problems()에 쌓아 뒀다
            }
            if (requiresTopicBoxes() && !topics.get(i).hasTopicBoxes()) {
                continue; // 글의 주제를 사람이 아직 안 썼다 — 건너뛴 수는 boxlessCount()가 알린다
            }
            if (best < 0 || isEarlier(topics.get(i), topics.get(best))) {
                best = i;
            }
        }
        if (best < 0) {
            return null;
        }
        return picked(best, topics.get(best));
    }

    /** 끈 편의 상자는 싣지 않는다(V68) — 개념편 상자가 없으면 배치가 개념편을 건너뛴다 */
    private static Picked picked(int index, TopicQueueFile.Entry e) {
        return new Picked(index, parseDomain(e.domain()), e.topic().trim(), e.memo(),
                e.beginnerTopicBox(), e.skipsAdvanced() ? null : e.advancedTopicBox(), e.id(),
                e.skipsConcept() ? null : e.conceptTopicBox(), e.skipsAdvanced(), e.beginnerCodeExamples());
    }

    /**
     * {@code a}가 {@code b}보다 차례가 앞서는가 — 위 규칙의 비교 부분.
     *
     * <p>같으면 {@code false}를 돌려주는 것이 중요하다. 그래야 앞선 항목이 자리를 지켜
     * <b>파일에 적힌 순서</b>가 타이브레이커가 된다(뒤 항목이 밀어내면 순서가 뒤집힌다).
     *
     * <p>날짜는 문자열로 비교한다. {@code YYYY-MM-DD}는 사전순과 시간순이 일치하는 형식이라
     * 파싱이 필요 없고, 손으로 깨뜨린 값이 있어도 예외로 죽지 않는다 — 이 자리에서 예외가 나면
     * 그날 문서 생성이 통째로 실패한다.
     */
    private static boolean isEarlier(TopicQueueFile.Entry a, TopicQueueFile.Entry b) {
        if (a.isNeverUsed() || b.isNeverUsed()) {
            return a.isNeverUsed() && !b.isNeverUsed();
        }
        return a.lastUsedAt().trim().compareTo(b.lastUsedAt().trim()) < 0;
    }

    /**
     * 형식이 잘못된 항목의 사유를 <b>파일 전체</b>에서 모은다 — 첫 번째 유효 항목에서 멈추지 않는다.
     *
     * <p><b>왜 전부 보나.</b> {@link #next}가 지나가는 길에만 사유를 남기면, 대기열 5번 항목의
     * 오타는 앞의 넷을 다 쓸 때까지(즉 <b>2주 뒤</b>) 아무도 모른다. 그때는 이미 "왜 내가 적은
     * 주제가 안 나오지?"를 겪은 뒤다. 오타는 적은 날 알아야 고칠 수 있다.
     */
    private static List<String> findProblems(List<TopicQueueFile.Entry> topics) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < topics.size(); i++) {
            TopicQueueFile.Entry entry = topics.get(i);
            if (entry == null || isUsable(entry)) {
                continue;
            }
            if (entry.topic() == null || entry.topic().isBlank()) {
                problems.add("%d번 항목에 topic이 비어 있어 건너뜁니다.".formatted(i + 1));
            } else {
                // TopicQueueExporter의 안내문과 같은 말을 써야 한다 — 파일이 "분야 코드"로 적으라 해 놓고
                // 오류는 "Domain 상수명"을 들이대면, 사람은 서로 다른 두 가지를 찾게 된다.
                problems.add("%d번 항목(\"%s\")의 domain이 \"%s\"라서 건너뜁니다 — 분야 코드(대문자·숫자·밑줄)를 그대로 적어야 합니다."
                        .formatted(i + 1, entry.topic(), entry.domain()));
            }
        }
        return problems;
    }

    /**
     * 쓸 수 있는 항목인지 — 범위 이름이 있고 분야가 아는 상수명이다.
     *
     * <p>V10에는 "아직 안 썼는가"도 조건에 있었다. 범위는 소진되지 않으므로 그 조건이 사라졌다
     * (V11) — 사용 기록은 <b>고르는 순서</b>를 정할 뿐 자격을 없애지 않는다.
     */
    private static boolean isUsable(TopicQueueFile.Entry entry) {
        return entry != null
                && entry.topic() != null && !entry.topic().isBlank()
                && parseDomain(entry.domain()) != null;
    }

    /**
     * 고른 주제 바로 뒤로 이어지는 같은 분야 주제들의 이름 — 분야가 바뀌는 줄에서 멈춘다.
     *
     * <p>대기열은 분야별 로드맵 블록으로 쌓여 있어, 이어지는 같은 분야 줄이 곧 "이 흐름의 뒤 편"이다.
     * 줄표(—) 뒤의 출발 장면은 떼고 개념 이름만 준다. 모델에겐 경계만 알리면 된다.
     */
    public List<String> laterTopicsInBlock(Picked picked) {
        List<String> later = new ArrayList<>();
        if (picked == null) {
            return later;
        }
        List<TopicQueueFile.Entry> topics = file.topics();
        for (int i = picked.index() + 1; i < topics.size(); i++) {
            TopicQueueFile.Entry entry = topics.get(i);
            if (!isUsable(entry) || !picked.domain().equals(parseDomain(entry.domain()))) {
                break;
            }
            String topic = entry.topic().trim();
            int dash = topic.indexOf(" — ");
            later.add(dash < 0 ? topic : topic.substring(0, dash).trim());
        }
        return later;
    }

    /**
     * 같은 분야 블록에서 이 편 앞에 오고 이미 문서가 나온 주제들 — 독자 점검이 "독자가 읽은 글"로 싣는다.
     * 아직 안 나온 주제를 넣으면 독자가 읽지 않은 글을 읽은 것으로 쳐, 진짜 막힘을 놓친다.
     * 코스 순서(앞→뒤)로 준다.
     */
    public List<String> earlierUsedTopicsInBlock(Picked picked) {
        List<String> earlier = new ArrayList<>();
        if (picked == null) {
            return earlier;
        }
        List<TopicQueueFile.Entry> topics = file.topics();
        for (int i = Math.min(picked.index(), topics.size()) - 1; i >= 0; i--) {
            TopicQueueFile.Entry entry = topics.get(i);
            if (!isUsable(entry) || !picked.domain().equals(parseDomain(entry.domain()))) {
                break;
            }
            if (entry.isNeverUsed()) {
                continue;
            }
            String topic = entry.topic().trim();
            int dash = topic.indexOf(" — ");
            earlier.add(0, dash < 0 ? topic : topic.substring(0, dash).trim());
        }
        return earlier;
    }

    /**
     * 같은 분야 주제의 노선도 역 번호 — 노선도는 분야마다 대기열 순서로 역을 세운다(StationCatalog).
     * 개념편 「선행 개념」의 "(N단계)"가 이 번호다. 형식이 잘못된 줄은 노선도에도 없어 세지 않는다.
     */
    public record Station(int number, Long id, String topic) {
    }

    /** 고른 주제와 같은 분야의 역 전부, 역 번호 순. 고른 주제도 들어 있다 */
    public List<Station> stationsInDomain(Picked picked) {
        List<Station> stations = new ArrayList<>();
        if (picked == null || picked.domain() == null) {
            return stations;
        }
        for (TopicQueueFile.Entry entry : file.topics()) {
            if (isUsable(entry) && picked.domain().equals(parseDomain(entry.domain()))) {
                stations.add(new Station(stations.size() + 1, entry.id(), entry.topic().trim()));
            }
        }
        return stations;
    }

    /**
     * id로 줄 하나를 꺼낸다(개념편만 만들기, 설계 2026-12-03 6.1 10번). 차례와 글의 주제 칸은 보지 않는다 —
     * 이미 입문편·심화편이 나간 주제를 사람이 골라 지목하는 길이다. 없거나 형식이 틀린 줄이면 {@code null}
     */
    public Picked byId(long id) {
        List<TopicQueueFile.Entry> topics = file.topics();
        for (int i = 0; i < topics.size(); i++) {
            TopicQueueFile.Entry e = topics.get(i);
            if (isUsable(e) && e.id() != null && e.id() == id) {
                return picked(i, e);
            }
        }
        return null;
    }

    /** 이 id의 주제가 자바 코드 문제도 내는가(V70). 없거나 못 쓰는 줄이면 거짓 */
    public boolean makesCodeProblems(long id) {
        return file.topics().stream()
                .anyMatch(e -> isUsable(e) && e.id() != null && e.id() == id && e.makesCodeProblems());
    }

    /** 사용 기록을 합친 마지막 사용일. 안 쓴 줄이면 {@code null} */
    public String lastUsedAtOf(Picked picked) {
        if (picked == null || picked.index() < 0 || picked.index() >= file.topics().size()) {
            return null;
        }
        TopicQueueFile.Entry e = file.topics().get(picked.index());
        return e == null || e.isNeverUsed() ? null : e.lastUsedAt().trim();
    }

    /** 고른 주제의 역 번호. 찾지 못하면 0 */
    public int stationNumberOf(Picked picked) {
        if (picked == null) {
            return 0;
        }
        int number = 0;
        List<TopicQueueFile.Entry> topics = file.topics();
        for (int i = 0; i < topics.size() && i <= picked.index(); i++) {
            TopicQueueFile.Entry entry = topics.get(i);
            if (isUsable(entry) && picked.domain().equals(parseDomain(entry.domain()))) {
                number++;
            }
        }
        return number;
    }

    /** 쓸 수 있는 범위 수 — "등록된 범위 3개"처럼 사람에게 알리는 용도. 형식 오류는 세지 않는다. */
    public int size() {
        return (int) file.topics().stream().filter(TopicQueue::isUsable).count();
    }

    /** 건너뛴 항목의 사유 목록 — 사람이 읽는 문장이다. 되쓰기 실패도 여기에 쌓인다. */
    public List<String> problems() {
        return problems;
    }

    /* ── 사용 표시(되쓰기) ────────────────────────────────────── */

    /**
     * 쓴 범위에 <b>마지막 사용일과 편수</b>를 사용 기록 파일에 적는다. 대기열 파일은 건드리지 않는다. 성공하면 {@code true}.
     *
     * <p><b>왜 생성 전이 아니라 후에 적나.</b> 먼저 적으면 생성이 실패했을 때 그 범위만 차례를
     * 잃는다 — 요금도 안 나갔는데 순환에서 뒤로 밀린다. 반대로 나중에 적으면 최악의 경우 같은
     * 범위가 한 번 더 걸리는데, 그건 검수 화면에서 눈에 보이고 손해도 작다.
     * <b>조용히 어긋나는 쪽보다 눈에 띄게 겹치는 쪽</b>을 고른다.
     *
     * <p><b>편수를 함께 적는 이유</b>: 범위는 마르는 순간이 온다. 문서는 계속 나오므로 실패가
     * 조용한데, 화면에 편수가 보이면 "Spring으로 벌써 스무 편이네"를 알아채고 범위를 갈아 끼운다.
     */
    public boolean markUsed(Path dir, Picked picked, LocalDate date) {
        try {
            if (picked.index() < 0 || picked.index() >= file.topics().size()) {
                return false; // 도달할 수 없는 경로(방어) — 인덱스는 이 클래스가 만든 값이다
            }
            TopicQueueFile.Entry used = file.topics().get(picked.index()).usedOn(date.toString());

            // 대기열 파일은 건드리지 않는다. 사용 기록 파일의 그 주제 줄만 고친다(앱과 쓰는 파일을 나눈다)
            TopicUsageFile.Usage record = new TopicUsageFile.Usage(
                    used.id(), used.domain(), used.topic(), used.lastUsedAt(), used.usedCount());
            usage.removeIf(u -> u.matches(used.id(), used.domain(), used.topic()));
            usage.add(record);
            usage.sort(java.util.Comparator.comparing(
                    (TopicUsageFile.Usage u) -> u.id() == null ? Long.MAX_VALUE : u.id())
                    .thenComparing(u -> u.topic() == null ? "" : u.topic()));

            Files.createDirectories(dir);
            Files.writeString(dir.resolve(usageFileOf(fileName)),
                    FileFormats.toJson(MAPPER, FileFormats.Kind.TOPIC_USAGE, new TopicUsageFile(USAGE_NOTE, usage)));
            return true;
        } catch (Exception e) {
            problems().add("사용 표시를 저장하지 못했습니다: " + e.getMessage());
            return false;
        }
    }

    /* ── 도우미 ───────────────────────────────────────────────── */

    /**
     * 분야 문자열 → 상수. 형식이 틀리면 {@code null}(예외를 던지지 않는다).
     *
     * <p>대소문자와 앞뒤 공백은 봐준다 — 손으로 적는 파일에서 그것까지 틀렸다고 항목을 버리는
     * 것은 엄격한 게 아니라 불친절한 것이다.
     *
     * <h2>Task 7 — "기본 분야에 있는가"를 더 이상 묻지 않는다(2026-09-22)</h2>
     *
     * <p>예전에는 형식이 맞아도 {@code DefaultDomains.isKnown}으로 한 번 더 걸렀다 — 옛 enum에
     * 없는 이름(예: 오타 {@code SPRING})을 걸러 내려던 것이었는데, 그 잣대가 <b>등록부가 DB로
     * 넘어간 지금은 관리자가 화면에서 추가한 새 분야까지 함께 거른다.</b> {@code MESSAGING}을
     * 화면에서 추가하고 대기열에 그 분야로 주제를 적어도, 이 검사가 남아 있으면 배치는
     * {@code MESSAGING}을 영원히 "모르는 분야"로 건너뛴다 — 화면에서 늘린 분야가 배치까지
     * 닿아야 한다는 이 작업의 목표와 정반대다.
     *
     * <p>그래서 지금은 <b>형식</b>만 본다. "그런 분야가 실제로 등록돼 있는가"는 이 클래스의 몫이
     * 아니라 저장하는 쪽의 몫이다 — 앱이 DB로 저장할 때는 {@code TopicQueueService.adopt}가
     * {@code DomainCatalog#exists}로 다시 확인한다(그 메서드 Javadoc 참고). 배치(CLI)는 그 다음
     * 확인 단계가 없지만, 이 파일은 관리 화면이 내보낸 산출물이 아니라 <b>사람이 손으로 적는</b>
     * 파일이라(클래스 상단 Javadoc) 원래도 "적어 둔 그대로 믿고 쓴다"는 전제 위에 있다 —
     * 형식이 맞는 분야명을 적었다면 사람이 실제로 의도한 분야로 본다.
     *
     * <p>{@code public}인 이유: 같은 파일을 앱 쪽에서도 읽는다({@code TopicQueueSyncRunner}).
     * "이 파일의 domain 문자열을 어떻게 읽는가"가 두 곳에 따로 있으면, 한쪽만 관대해져
     * <b>배치는 건너뛴 항목을 앱은 흡수하는</b> 어긋남이 난다.
     */
    public static DomainCode parseDomain(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            // 형식이 틀린 값(예: 하이픈이 든 spring-boot)은 DomainCode.of가 IllegalArgumentException을
            // 던져 아래 catch로 빠진다 — 그 줄만 건너뛰고 나머지 대기열은 살린다.
            return DomainCode.of(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
