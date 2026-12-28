package project.study.study_project.admin.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.admin.dto.AdminBatchStatus;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.llm.client.GeneratedDocumentItem;
import project.study.study_project.llm.domain.DraftStatus;
import project.study.study_project.llm.dto.GeneratedBatchFile;
import project.study.study_project.llm.dto.GeneratedDocumentFile;
import project.study.study_project.llm.repository.GeneratedDocumentDraftRepository;
import project.study.study_project.llm.repository.GeneratedProblemDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.llm.service.BatchDomainForecast;
import project.study.study_project.llm.service.DomainSettingService;
import project.study.study_project.llm.support.BatchCountRule;
import project.study.study_project.llm.support.DocumentEditionRule;
import project.study.study_project.domainsetting.support.DomainEntry;
import project.study.study_project.llm.support.GenerationSchedule;
import project.study.study_project.llm.support.ProblemItemRule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 배치 현황 화면이 읽는 것들을 한곳에 모은다 — 2026-09-01 신설(docs/14).
 *
 * <p><b>왜 서비스가 파일을 읽나.</b> 배치의 상태는 절반이 DB 밖에 있다. 무엇이 만들어졌는지는
 * {@code generated/} 폴더의 파일이고, 무엇이 들어왔는지는 DB의 이력 테이블이다. 둘을 맞춰 봐야
 * "만들어졌는데 아직 안 들어온 것"이 보이는데, 그게 이 화면에서 가장 자주 찾게 되는 답이다
 * (앱을 며칠 안 켜면 그대로 쌓인다).
 *
 * <p><b>로컬 앱에서만 뜻이 있다.</b> 배포된 서버에는 {@code generated/} 폴더가 없다 —
 * 그 폴더는 저장소의 것이고 배치도 GitHub Actions에서 돈다. 폴더가 없으면 파일 관련 칸이
 * 빈 채로 나가고 나머지(설정·주기·이력)는 그대로 답한다. <b>예외를 던지지 않는다</b> —
 * 이 화면은 진단용이라, 한 조각을 못 읽는다고 나머지까지 못 보게 되는 쪽이 더 나쁘다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminBatchService {

    /** 예약 실행이 쓰는 결과 파일 이름 — 접미사가 붙지 않은 날짜 그대로. */
    private static final Pattern SCHEDULED_FILE = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})\\.json$");

    /** 이력 목록에 실어 보낼 최근 건수. 화면 한 눈에 들어오는 만큼만 — 더 필요하면 파일을 본다. */
    private static final int RECENT_IMPORTS = 15;

    /** 개념 문서가 쌓이는 하위 폴더({@code DraftGeneratorCli}와 같은 이름이어야 한다). */
    private static final String DOCUMENT_SUBDIR = "documents";

    /**
     * 달력이 거슬러 올라가는 주기 수(과거)와 앞서 보여 주는 주기 수(미래).
     *
     * <p>4 + 1 + 1(오늘이 든 주기) = 6줄 24일. 더 늘리면 화면을 스크롤해야 하고, 줄이면
     * "언제부터 빠졌나"를 답하지 못한다 — 배치가 조용히 죽어 있던 기간이 실제로 2~3주였다(docs/14).
     */
    private static final int PAST_CYCLES = 4;
    private static final int FUTURE_CYCLES = 1;

    /** 수확 집계 기간. 한 달이면 주기가 일곱 번 넘게 돌아 한두 번의 실패에 숫자가 흔들리지 않는다. */
    private static final int HARVEST_DAYS = 30;

    private final ImportedDraftFileRepository importedDraftFileRepository;
    private final GeneratedProblemDraftRepository generatedProblemDraftRepository;
    private final GeneratedDocumentDraftRepository generatedDocumentDraftRepository;
    private final ObjectMapper objectMapper;

    /**
     * 날짜 순환이 도는 분야와 그 순서의 출처 — 분야 설정 화면이 고치는 {@code domain_setting} 테이블.
     *
     * <p>전에는 yml {@code batch-domains}를 {@code @Value}로 받아 {@code planFor}를 돌렸다. 그 값은
     * 이제 새 행의 초기값이자 파일이 없을 때의 폴백일 뿐이라, 설정 화면에서 순서를 바꾸고 커밋하면
     * 배치와 설정 미리보기는 새 순서로 도는데 <b>이 화면만 옛 순서</b>를 보여 줬다(최종 리뷰
     * Important 1). 이 화면의 존재 이유가 "설정과 실제가 어긋난 것을 한눈에 보는 것"인데 정작 이
     * 화면이 어긋나 있었다.
     *
     * <p>목록을 필드에 굳히지 않고 {@link #getStatus()}가 불릴 때마다 읽는다
     * ({@code LlmProblemService}와 같은 판단 — 굳히면 재시작해야 반영된다).
     */
    private final DomainSettingService domainSettingService;

    /**
     * 문서가 아직 없는 앞날 주기의 분야 — 주제 대기열의 차례를 따른다(2026-10-03).
     * 분야 설정 미리보기와 <b>같은 예측</b>을 써야 두 화면이 같은 분야를 말한다.
     */
    private final BatchDomainForecast batchDomainForecast;

    // yml 스위치와 GitHub 워크플로가 둘 다 켜져야 켜짐이다(SR #367)
    private final BatchWorkflowSwitch batchWorkflowSwitch;

    @Value("${llm.generation.batch-type:auto}")
    private String batchType;

    @Value("${llm.generation.batch-count:5}")
    private int batchCount;

    // 난이도별 배분(2026-09-05). 이 값이 CLI가 읽는 것과 어긋나면 화면이 거짓말을 한다 —
    // cycle-anchor에 적어 둔 것과 같은 이유다. 기본값 문자열도 BatchCountRule.DEFAULT_SPEC에서
    // 꺼내 쓰고 싶지만 @Value는 상수 표현식만 받으므로, 어긋나지 않게 테스트가 둘을 대조한다.
    @Value("${llm.generation.batch-count-by-difficulty:BEGINNER=7,INTERMEDIATE=5,ADVANCED=3}")
    private String batchCountByDifficulty;

    // 주기의 0일차(2026-09-02 신설). 이 값이 CLI가 읽는 것과 어긋나면 <b>화면이 거짓말을 한다</b> —
    // "오늘은 문서일"이라고 띄우는데 배치는 고급 문제를 만든다. 기본값을 에포크로 둔 것도 같은
    // 이유다: 설정이 없으면 양쪽 다 앵커 없던 시절의 위상을 쓴다(GenerationSchedule.DEFAULT_ANCHOR).
    @Value("${llm.generation.cycle-anchor:1970-01-01}")
    private LocalDate cycleAnchor;

    @Value("${llm.import.dir:generated}")
    private String importDir;

    @Transactional(readOnly = true)
    public AdminBatchStatus getStatus() {
        // 한국 날짜로 센다. 워크플로도 KST로 바꿔 CLI에 넘기므로 기준을 맞춰야
        // 화면이 말하는 "오늘"과 배치가 계산한 "오늘"이 같은 날이 된다.
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        Path dir = Path.of(importDir);

        // 분야 순서는 <지금> 테이블에서 읽는다(domainSettingService 필드 주석). 한 번 읽어 오늘 카드와
        // 달력에 같은 목록을 넘긴다 — 따로 읽으면 그 사이 저장이 끼어들 때 한 화면에 두 순서가 섞인다.
        //
        // Task 7(2026-09-22): 빈 목록 보정을 이제 여기서 직접 한다. 예전에는 GenerationSchedule.planFor가
        // 빈 목록을 조용히 넓혀 줬는데, "전체"의 뜻이 자리마다 달라서(task-7-brief 표) 그 클래스가
        // 넓히는 일을 그만뒀다(GenerationSchedule.requireCandidates 참고) — 넓히는 책임은 이제
        // 부르는 쪽 몫이다. 실무에서는 batchDomains()가 비는 일이 거의 없다(마지막으로 켜진 분야는
        // 끌 수 없다, DOMAIN_002) — 빈 표가 첫 기동 시드 직전의 아주 짧은 순간에만 가능하다. 그래도
        // 이 화면이 그 틈에 500으로 죽는 것보다는, 등록부의 전체 행으로 방어하는 편이 안전하다.
        List<DomainCode> batchDomains = widenIfEmpty(domainSettingService.batchDomains());

        AdminBatchStatus.TodayPlan plan = planOf(today, dir, batchDomains);
        // 개수는 <오늘 난이도의> 값을 싣는다(2026-09-05). 난이도별 배분이 생긴 뒤로도
        // batch-count를 그대로 보여 주면 초급 날에도 화면은 "5건"이라 말하는데 실제로는 7건이
        // 나온다 — 이 화면의 존재 이유가 "설정과 실제가 어긋난 것을 한눈에 보는 것"이라
        // (클래스 주석) 그 자리에서 어긋나면 화면이 없느니만 못하다.
        // 문서일에는 difficulty가 null이고, 그때는 만들 문제가 없으므로 폴백 값이 실린다.
        int count = BatchCountRule.countFor(batchCountByDifficulty, plan.difficulty(), batchCount);
        // 파일이 이미 있는 날은 <그 파일에 든 수>가 오늘 들어오는 수다.
        Integer producedToday = plan.fromFile() ? producedToday(dir, today) : null;
        if (producedToday != null) {
            count = producedToday;
        }

        return new AdminBatchStatus(
                batchWorkflowSwitch.dailyEnabled(), batchType, count, today,
                plan,
                calendar(dir, today, batchDomains),
                harvest(today),
                generatedProblemDraftRepository.countByStatus(DraftStatus.PENDING),
                generatedDocumentDraftRepository.countByStatus(DraftStatus.PENDING),
                recentImports(),
                waitingFiles(dir),
                blockedDates(dir, today),
                nextDocumentDate(dir, plan, today),
                yieldByDifficulty(dir, today));
    }

    /**
     * 배치 후보가 비어 있으면 등록부의 전체 행으로 넓힌다(Task 7, 2026-09-22).
     *
     * <p>{@code domainSettingService.batchDomains()}(켜진 분야만)가 빈 목록을 줄 수 있는 경우는
     * 이론상 {@code domain_setting} 표 자체가 완전히 비어 있을 때뿐이다 — 행이 하나라도 있으면
     * "마지막으로 켜진 분야는 끌 수 없다"(DOMAIN_002)가 항상 1개 이상을 보장한다. 표가 완전히
     * 비는 순간은 첫 기동 시드({@code DomainSettingSyncRunner})가 끝나기 <b>전</b>뿐이라 사실상
     * 닿지 않는 경로지만, {@link GenerationSchedule}이 더는 빈 목록을 조용히 넓혀 주지 않으므로
     * (Task 7 — 넓히는 책임이 호출자로 옮겨 왔다) 이 화면이 그 순간에 500으로 죽지 않도록
     * 방어선을 여기 둔다.
     */
    private List<DomainCode> widenIfEmpty(List<DomainCode> domains) {
        if (!domains.isEmpty()) {
            return domains;
        }
        return domainSettingService.all().stream().map(DomainEntry::code).toList();
    }

    /**
     * 대기열의 "다음 차례" 범위가 실제로 쓰일 날 — 오늘이 문서일이면 오늘이다.
     *
     * <p>주기 길이를 여기서 다시 세지 않고 {@link GenerationSchedule#CYCLE_DAYS}를 쓴다.
     * {@code planOf}가 {@code dayInCycle}을 문서 날짜와의 차이로 얻는 것과 같은 이유다 —
     * 같은 계산이 두 벌이 되면 <b>화면만 조용히 틀린다</b>.
     */
    private LocalDate nextDocumentDate(Path dir, AdminBatchStatus.TodayPlan plan, LocalDate today) {
        LocalDate date = plan.documentDay()
                ? today
                : plan.documentDate().plusDays(GenerationSchedule.CYCLE_DAYS);
        // 문서 파일이 미리 있는 날은 배치가 건너뛰어 대기열 주제를 쓰지 않는다
        while (Files.exists(dir.resolve(DOCUMENT_SUBDIR).resolve(date + ".json"))) {
            date = date.plusDays(GenerationSchedule.CYCLE_DAYS);
        }
        return date;
    }

    /**
     * 하루 한 칸의 달력 — 지난 네 주기부터 다음 주기까지, <b>주기 경계에 맞춰</b> 24일.
     *
     * <p><b>왜 이게 필요했나.</b> 같은 사실이 세 표에 흩어져 있었다. 파일이 있는데 안 들어온 것은
     * "안 들어온 파일", 앞으로 건너뛸 날은 "막힌 주기", 들어온 것은 "최근 들여오기". 정작 가장
     * 자주 묻는 <b>"며칠부터 안 나왔지"</b>는 어느 표도 답하지 않았다 — 그건 <b>없는 날짜</b>에
     * 대한 질문이라 어느 목록에도 줄이 생기지 않기 때문이다. 날짜를 축으로 깔면 빈 날이 곧 답이다.
     *
     * <p>시작을 오늘 주기의 문서일에서 역산해 잡는다. 그래야 4칸이 정확히 문서·초급·중급·고급이
     * 되어, 줄 하나가 주기 하나로 읽힌다(칸 순서가 어긋나면 달력이 아니라 숫자 나열이 된다).
     *
     * <p>파일 존재 여부를 하루씩 {@link Files#exists}로 묻는다 — 24번이면 폴더를 훑는 것보다 싸고,
     * 무엇보다 <b>파일 이름 규칙을 배치와 똑같이 적는</b> 코드가 된다(접미사 파일은 세지 않는다는
     * 규칙이 자연히 지켜진다 — 이름이 정확히 {@code <날짜>.json}인 것만 묻기 때문).
     */
    private List<AdminBatchStatus.DayCell> calendar(Path dir, LocalDate today, List<DomainCode> batchDomains) {
        LocalDate start = GenerationSchedule.planFor(today, batchDomains, cycleAnchor)
                .documentDate()
                .minusDays((long) GenerationSchedule.CYCLE_DAYS * PAST_CYCLES);
        int totalDays = GenerationSchedule.CYCLE_DAYS * (PAST_CYCLES + FUTURE_CYCLES + 1);

        // 1) 하루씩 계획과 파일명을 정한다.
        List<LocalDate> dates = new ArrayList<>();
        List<GenerationSchedule.Plan> plans = new ArrayList<>();
        List<String> filenames = new ArrayList<>();
        for (int i = 0; i < totalDays; i++) {
            LocalDate date = start.plusDays(i);
            GenerationSchedule.Plan plan = GenerationSchedule.planFor(date, batchDomains, cycleAnchor);
            dates.add(date);
            plans.add(plan);
            filenames.add(plan.documentDay() ? DOCUMENT_SUBDIR + "/" + date + ".json" : date + ".json");
        }

        // 2) 들여오기 이력은 한 번에 읽는다. 하루마다 existsById를 부르면 24번 왕복하는데,
        //    이 화면은 진단용이라 느려도 되지만 <b>이유 없이</b> 느릴 필요는 없다.
        Map<String, Integer> imported = new HashMap<>();
        importedDraftFileRepository.findAllById(filenames)
                .forEach(f -> imported.put(f.getFilename(), f.getDraftCount()));

        // 3) 근거 문서는 주기마다 한 번만 읽는다(같은 주기의 나흘이 같은 파일을 가리킨다).
        //    읽는 것은 분야 하나다 — 파일이 없으면 null이고, 그것이 곧 "폴백"이라는 뜻이기도 하다.
        //    Optional로 감싸는 이유: HashMap.computeIfAbsent는 null을 "아직 안 셈"으로 보고 매번 다시 읽는다.
        Map<LocalDate, java.util.Optional<DomainCode>> documentDomains = new HashMap<>();

        // 4) 문서가 아직 없는 앞날 주기는 대기열 차례로 분야를 댄다(batchDomainForecast 필드 주석).
        Map<LocalDate, BatchDomainForecast.Forecast> forecasts = batchDomainForecast.forDocumentDates(
                plans.stream().map(GenerationSchedule.Plan::documentDate).toList());

        List<AdminBatchStatus.DayCell> cells = new ArrayList<>();
        for (int i = 0; i < totalDays; i++) {
            LocalDate date = dates.get(i);
            GenerationSchedule.Plan plan = plans.get(i);
            String filename = filenames.get(i);

            boolean fileExists = Files.exists(dir.resolve(filename));
            Integer draftCount = imported.get(filename);
            AdminBatchStatus.DayState state = stateOf(fileExists, draftCount != null, date, today);

            // 폴백 여부는 문제일에만 뜻이 있다. 문서일은 스스로가 근거를 만드는 날이다.
            //
            // <b>근거 문서일이 아직 안 온 날은 표시하지 않는다</b>(실물에서 걸렸다 — 2026-09-08).
            // 다음다음 주기의 문제일 셋이 전부 "근거없음"으로 떴는데, 그 주기의 문서일 자체가
            // 나흘 뒤였다. 아직 만들 차례가 아닌 것을 결함처럼 칠하면 경고가 값을 잃는다.
            // 반대로 <b>내일</b> 문제일의 근거 문서가 어제 안 나온 것은 진짜 경고다 — 그건 남는다.
            java.util.Optional<DomainCode> documentDomain = documentDomains.computeIfAbsent(
                    plan.documentDate(), d -> java.util.Optional.ofNullable(documentDomainAt(dir, d)));
            boolean fallback = !plan.documentDay()
                    && !plan.documentDate().isAfter(today)
                    && documentDomain.isEmpty();

            // 칸에 찍을 분야·난이도 — 2026-09-19에 "계획"에서 "실제"로 바꿨다.
            //
            // 전에는 plan 값을 그대로 찍었다. 그런데 plan.domain()은 날짜로 계산한 분야일 뿐이고,
            // 배치는 문서를 주제 대기열에서 꺼내 <문서의 분야>로 문제를 만든다(alignDomainWithDocument).
            // 그래서 지난 네 주기 16칸이 전부 실제와 다른 분야를 달고 있었다 — 오늘 카드(planOf)는
            // 이미 문서 쪽을 따르는데 달력만 계획을 따라, 한 화면 안에서 두 답이 나왔다.
            //
            // 우선순위: 결과 파일(그날 실제로 나온 것) > 근거 문서의 분야(곧 나올 것)
            //          > 대기열 차례(문서가 아직 없는 앞날) > 계획.
            // 파일을 맨 앞에 두는 이유는 08-29에 손으로 채운 파일들 때문이다. 옛 위상으로 만들어져
            // 계획과 난이도까지 다른데(예: 09-21 계획 중급, 파일은 초급), 그날 배치는 파일이
            // 있어 건너뛰므로 <들어오는 것은 파일 내용>이다. 화면은 들어올 것을 말해야 한다.
            DomainCode domain = documentDomain.orElseGet(() -> forecastOr(forecasts, plan));
            Difficulty difficulty = plan.difficulty();
            Integer produced = null;
            List<String> shortfallReasons = null;
            if (!plan.documentDay() && fileExists) {
                GeneratedBatchFile file = readBatchFile(dir.resolve(filename));
                if (file != null && file.domain() != null) {
                    domain = file.domain();
                }
                if (file != null && file.difficulty() != null) {
                    difficulty = file.difficulty();
                }
                produced = file == null ? null : producedCount(file);
                // 이미 읽은 파일에서 꺼내기만 한다 — 이유를 보려고 파일을 한 번 더 열 까닭이 없다.
                shortfallReasons = file == null ? null : file.shortfallReasons();
            }
            // 요청 수는 <파일의 난이도>로 정한다. 손으로 채운 파일은 계획과 난이도가 다를 수 있어서,
            // 계획 난이도로 세면 초급 파일(5건)에 "고급 요청 3건"을 대 5/3이 찍힌다.
            Integer requested = plan.documentDay() ? null : requestedFor(date, difficulty);

            cells.add(new AdminBatchStatus.DayCell(
                    date,
                    (int) (date.toEpochDay() - plan.documentDate().toEpochDay()),
                    plan.documentDay(), domain, difficulty,
                    state, filename,
                    state == AdminBatchStatus.DayState.IMPORTED ? draftCount : null,
                    fallback, requested, produced, shortfallReasons));
        }
        return cells;
    }

    /**
     * 난이도별 배분이 생긴 날(2026-09-05). 그 전의 파일은 난이도와 무관하게 {@code batch-count}(5)로 요청했다.
     *
     * <p>이 경계가 없으면 09-04 초급 파일(5건)이 "7건 중 5건"으로 찍혀 <b>있지도 않은 부족</b>이
     * 달력과 수확률에 섞인다. 파일에 요청 수를 적어 두지 않았으므로 그때의 설정을 여기서 되살린다.
     * 이 설정을 또 바꾸면 경계를 하나 더 둬야 한다 — 그 수고가 싫으면 결과 파일에
     * 요청 수를 싣는 쪽이 근본 해결이다(지금은 CLI까지 건드릴 값이 없어 미뤘다).
     */
    private static final LocalDate COUNT_SPLIT_SINCE = LocalDate.of(2026, 9, 5);

    /** 그날 요청한 문제 수. 난이도를 모르면(폴백 파일 등) {@code null}로 두어 화면이 분수를 안 그리게 한다. */
    private Integer requestedFor(LocalDate date, Difficulty difficulty) {
        if (difficulty == null) {
            return null;
        }
        if (date.isBefore(COUNT_SPLIT_SINCE)) {
            return batchCount;
        }
        return BatchCountRule.countFor(batchCountByDifficulty, difficulty, batchCount);
    }

    /**
     * 지문이 있는 문항 수. CLI가 저장 직전에 빈 항목을 빼지만({@code dropBlankQuestions}), 그 전에 만든
     * 파일과 사람이 고친 파일에는 껍데기가 남아 있을 수 있어 여기서도 거른다.
     * 판정은 CLI와 <b>같은 규칙</b>을 부른다 — 따로 적으면 CLI 로그의 "3개 중 1개"와 화면의 분수가 갈라진다.
     */
    private static int producedCount(GeneratedBatchFile file) {
        if (file.problems() == null) {
            return 0;
        }
        return (int) file.problems().stream()
                .filter(p -> p != null && !ProblemItemRule.hasBlankQuestion(p))
                .count();
    }

    /**
     * 최근 {@link #HARVEST_DAYS}일 예약 실행의 난이도별 수확률.
     *
     * <p>기간을 승인율({@link #harvest})과 같은 30일로 맞춘다. 두 숫자가 화면에 나란히 놓이는데
     * 기간이 다르면 "나온 것 중 몇이 승인됐나"로 이어 읽을 수 없다.
     * 앞날 파일은 뺀다 — 손으로 미리 채운 것이라 예약 실행의 성적이 아니다.
     */
    private List<AdminBatchStatus.DifficultyYield> yieldByDifficulty(Path dir, LocalDate today) {
        LocalDate since = today.minusDays(HARVEST_DAYS - 1L);
        Map<Difficulty, int[]> sums = new EnumMap<>(Difficulty.class);   // [runs, requested, produced, shortRuns]
        for (Difficulty d : Difficulty.values()) {
            sums.put(d, new int[4]);
        }
        for (String name : collectJson(dir)) {
            var matcher = SCHEDULED_FILE.matcher(name);
            if (!matcher.matches()) {
                continue;   // 접미사 파일 = 손 실행
            }
            LocalDate date = LocalDate.parse(matcher.group(1));
            if (date.isBefore(since) || date.isAfter(today)) {
                continue;
            }
            GeneratedBatchFile file = readBatchFile(dir.resolve(name));
            if (file == null || file.difficulty() == null) {
                continue;
            }
            int requested = requestedFor(date, file.difficulty());
            int produced = producedCount(file);
            int[] s = sums.get(file.difficulty());
            s[0]++;
            s[1] += requested;
            s[2] += produced;
            if (produced < requested) {
                s[3]++;
            }
        }
        return sums.entrySet().stream()
                .map(e -> new AdminBatchStatus.DifficultyYield(
                        e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3]))
                .toList();
    }

    /**
     * 그 날짜 문서 파일의 분야. 파일이 없거나 못 읽으면 {@code null}.
     *
     * <p>{@link #sourceOf}와 달리 편(입문·심화)을 고르지 않는다. 분야는 파일 머리에 한 번만
     * 적혀 있어 두 편이 같은 값을 공유하기 때문이다.
     */
    private DomainCode documentDomainAt(Path dir, LocalDate documentDate) {
        Path file = dir.resolve(DOCUMENT_SUBDIR).resolve(documentDate + ".json");
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return objectMapper.readValue(file.toFile(), GeneratedDocumentFile.class).domain();
        } catch (JacksonException e) {
            // 못 읽는 문서는 "없는 문서"와 같게 다룬다 — sourceOf와 같은 판단이다.
            log.warn("근거 문서를 읽지 못했습니다: {} — {}", file, e.getMessage());
            return null;
        }
    }

    /**
     * 문제 결과 파일을 읽는다. 못 읽으면 {@code null} — 달력 한 칸 때문에 화면 전체를 죽이지 않는다.
     *
     * <p>본문(문제 배열)까지 통째로 읽는다. 머리의 분야·난이도만 필요하지만, 24칸 중 파일이 있는
     * 날은 많아야 스무 개이고 한 파일이 수십 KB라 부분 파싱을 따로 짜는 값을 못 한다.
     */
    private GeneratedBatchFile readBatchFile(Path file) {
        try {
            return objectMapper.readValue(file.toFile(), GeneratedBatchFile.class);
        } catch (JacksonException e) {
            log.warn("생성 결과 파일을 읽지 못했습니다: {} — {}", file, e.getMessage());
            return null;
        }
    }

    /**
     * 칸 하나의 상태 판정 — 파일이 있나 / 들어왔나 / 지난 날인가 세 가지로 갈린다.
     *
     * <p>오늘은 <b>지난 날 쪽</b>으로 센다. 배치는 01:17에 도는데 이 화면을 여는 시각은 대개
     * 그 뒤라, 오늘 칸이 비어 있으면 그건 "예정"이 아니라 "안 나왔다"는 뜻일 때가 많다.
     * 새벽에 열어 잘못 놀라는 쪽이, 며칠씩 빠진 것을 "예정"으로 읽고 지나치는 쪽보다 싸다.
     */
    private AdminBatchStatus.DayState stateOf(boolean fileExists, boolean isImported,
                                              LocalDate date, LocalDate today) {
        if (fileExists) {
            if (isImported) {
                return AdminBatchStatus.DayState.IMPORTED;
            }
            return date.isAfter(today)
                    ? AdminBatchStatus.DayState.PRESET   // 앞으로의 날 = 미리 만들어 둔 몫
                    : AdminBatchStatus.DayState.WAITING; // 지난 날 = 앱을 켜면 들어온다
        }
        return date.isAfter(today)
                ? AdminBatchStatus.DayState.PLANNED
                : AdminBatchStatus.DayState.MISSING;
    }

    /**
     * 최근 30일 수확 — 만든 초안이 승인까지 갔는지.
     *
     * <p>기준 시각을 한국 날짜의 자정으로 잡는다. {@code now().minusDays(30)}으로 하면 화면을
     * 여는 시각에 따라 경계에 걸친 하루가 들어왔다 나갔다 해서, 새로고침만 했는데 숫자가
     * 달라진다. 날짜로 자르면 하루 종일 같은 답이 나온다.
     */
    private AdminBatchStatus.Harvest harvest(LocalDate today) {
        LocalDateTime since = today.minusDays(HARVEST_DAYS - 1L).atStartOfDay();
        Map<DraftStatus, Long> counts = new EnumMap<>(DraftStatus.class);
        generatedProblemDraftRepository.countByStatusSince(since)
                .forEach(row -> counts.put(row.getStatus(), row.getCnt()));

        long approved = counts.getOrDefault(DraftStatus.APPROVED, 0L);
        long rejected = counts.getOrDefault(DraftStatus.REJECTED, 0L);
        long pending = counts.getOrDefault(DraftStatus.PENDING, 0L);
        return new AdminBatchStatus.Harvest(
                HARVEST_DAYS, approved + rejected + pending, approved, rejected, pending);
    }

    /**
     * 오늘의 주기와, 그 주기가 근거로 삼을 문서가 실제로 있는지.
     *
     * <p><b>분야는 문서가 이긴다.</b> 배치도 그렇게 한다({@code DraftGeneratorCli}의
     * {@code alignDomainWithDocument}) — 주기가 가리킨 분야와 문서의 분야가 다르면 문서 쪽으로
     * 맞춘다. 화면이 주기 분야만 보여 주면 실제로 나오는 것과 달라지므로 <b>둘 다</b> 싣는다.
     */
    private AdminBatchStatus.TodayPlan planOf(LocalDate today, Path dir, List<DomainCode> batchDomains) {
        GenerationSchedule.Plan plan = GenerationSchedule.planFor(today, batchDomains, cycleAnchor);
        // dayInCycle을 다시 계산하지 않고 <문서 날짜와의 차이>로 얻는다. 주기 길이를 여기서 또
        // 나눠 세면 GenerationSchedule의 계산과 갈라질 수 있고, 그때 화면만 조용히 틀린다.
        int dayInCycle = (int) (today.toEpochDay() - plan.documentDate().toEpochDay());

        // 난이도를 함께 넘긴다(2026-09-14). 배치는 난이도에 따라 편을 갈라 읽는데
        // 여기서 안 넘기면 화면이 늘 입문편 slug를 찍는다 — 실제로 그랬다.
        SourceInfo source = sourceOf(dir, plan.documentDate(), plan.difficulty());
        // 문서가 아직 없으면(문서일 아침 등) 대기열 차례를 본다 — 달력의 같은 칸과 답이 같아야 한다.
        DomainCode actual = source.domain() != null ? source.domain()
                : forecastOr(batchDomainForecast.forDocumentDates(List.of(plan.documentDate())), plan);

        // 오늘 결과 파일이 이미 있으면 그 파일이 이긴다 — 달력의 오늘 칸과 같은 우선순위다.
        // 카드만 주기 계획을 말하면 한 화면에서 "중급"(카드)과 "고급"(달력)이 함께 뜬다.
        // 손으로 미리 채운 파일이 있는 날 실제로 그랬다(2026-10-03).
        Difficulty difficulty = plan.difficulty();
        String documentSlug = source.slug();
        boolean fromFile = false;
        if (!plan.documentDay()) {
            Path todayFile = dir.resolve(today + ".json");
            GeneratedBatchFile file = Files.exists(todayFile) ? readBatchFile(todayFile) : null;
            if (file != null && file.domain() != null) {
                actual = file.domain();
                difficulty = file.difficulty() != null ? file.difficulty() : difficulty;
                // 근거 문서도 파일에 적힌 것을 싣는다 — 이번 주기 문서를 그대로 두면
                // 네트워크 문제 옆에 JWT 문서가 근거로 찍힌다.
                documentSlug = file.documentSlug();
                fromFile = true;
            }
        }

        return new AdminBatchStatus.TodayPlan(
                dayInCycle, plan.documentDay(), actual, plan.domain(), difficulty,
                plan.documentDate(), documentSlug, plan.difficulty(), fromFile);
    }

    /** 오늘 결과 파일에 든 문항 수. 파일이 없거나 못 읽으면 {@code null}. */
    private Integer producedToday(Path dir, LocalDate today) {
        Path todayFile = dir.resolve(today + ".json");
        GeneratedBatchFile file = Files.exists(todayFile) ? readBatchFile(todayFile) : null;
        return file == null ? null : producedCount(file);
    }

    /** 그 주기에 예측이 있으면 예측 분야를, 없으면 날짜 순환이 계산한 분야를 쓴다. */
    private static DomainCode forecastOr(Map<LocalDate, BatchDomainForecast.Forecast> forecasts,
                                         GenerationSchedule.Plan plan) {
        BatchDomainForecast.Forecast forecast = forecasts.get(plan.documentDate());
        return forecast == null ? plan.domain() : forecast.domain();
    }

    /** 근거 문서에서 화면이 쓰는 두 가지. 둘 다 없을 수 있다(파일이 없거나 못 읽는 경우). */
    private record SourceInfo(String slug, DomainCode domain) {
        static final SourceInfo NONE = new SourceInfo(null, null);
    }

    /**
     * 근거 문서의 slug와 분야 — 파일이 없거나 못 읽으면 둘 다 {@code null}.
     *
     * <p>여기서 검수 상태(거절됐는지)까지 보지는 않는다. 그건 배치가 스냅샷 파일로 판단하는
     * 일이고, 이 화면이 답하려는 것은 <b>"근거로 삼을 파일이 있기는 한가"</b>다.
     * 없으면 그날은 폴백으로 돌고, 그 사실이 slug의 빈 값으로 드러난다.
     *
     * @param difficulty 오늘의 난이도. 문서일이면 {@code null}이고, 그때는 입문편 slug가 나온다 —
     *                   그날은 문서를 읽는 날이 아니라 만드는 날이라 고를 편이 없다
     */
    private SourceInfo sourceOf(Path dir, LocalDate documentDate, Difficulty difficulty) {
        Path file = dir.resolve(DOCUMENT_SUBDIR).resolve(documentDate + ".json");
        if (!Files.exists(file)) {
            return SourceInfo.NONE;
        }
        try {
            GeneratedDocumentFile parsed = objectMapper.readValue(file.toFile(), GeneratedDocumentFile.class);
            // 배치가 쓰는 것과 <같은 규칙으로> 편을 고른다. 여기에 조건을 직접 적으면
            // 2026-09-14까지의 상태로 돌아간다 — 화면은 입문편 slug를 찍는데 배치는
            // 심화편으로 돌고, 정작 이 화면이 그 어긋남을 잡으라고 있는 화면이었다.
            GeneratedDocumentItem edition = DocumentEditionRule.pick(parsed, difficulty);
            if (edition == null) {
                return SourceInfo.NONE;
            }
            return new SourceInfo(edition.slug(), parsed.domain());
        } catch (JacksonException e) {
            // 못 읽는 것도 "근거가 없다"와 같은 결과다 — 화면을 죽이지 않고 로그만 남긴다.
            log.warn("근거 문서를 읽지 못했습니다: {} — {}", file, e.getMessage());
            return SourceInfo.NONE;
        }
    }

    private List<AdminBatchStatus.ImportRecord> recentImports() {
        return importedDraftFileRepository.findTop15ByOrderByImportedAtDesc().stream()
                .map(f -> new AdminBatchStatus.ImportRecord(
                        f.getFilename(), f.getImportedAt(), f.getDraftCount()))
                .toList();
    }

    /**
     * 만들어졌는데 아직 안 들어온 파일 — 문제 파일과 문서 파일을 함께 본다.
     *
     * <p>이력의 열쇠는 <b>파일명</b>인데 문서는 {@code documents/} 접두가 붙는다
     * ({@code DocumentImportService}). 접두를 빠뜨리면 문서 파일이 늘 "안 들어온 것"으로 보이므로
     * 같은 규칙으로 맞춘다 — 이 화면이 <b>매번 거짓 경보를 울리면 아무도 안 보게 된다</b>.
     */
    private List<String> waitingFiles(Path dir) {
        List<String> waiting = new ArrayList<>();
        collectJson(dir).forEach(name -> {
            if (!importedDraftFileRepository.existsById(name)) {
                waiting.add(name);
            }
        });
        collectJson(dir.resolve(DOCUMENT_SUBDIR)).forEach(name -> {
            String key = DOCUMENT_SUBDIR + "/" + name;
            if (!importedDraftFileRepository.existsById(key)) {
                waiting.add(key);
            }
        });
        return waiting;
    }

    /**
     * 앞으로의 날짜 중 결과 파일이 <b>이미 있는</b> 것 — 그날 예약 실행은 아무것도 하지 않는다.
     *
     * <p>지난 날짜는 세지 않는다. 이미 지나간 날에 파일이 있는 것은 정상(그날 실제로 돌았다)이고,
     * 섞어서 보여 주면 목록이 길어져 정작 앞으로 죽을 날짜가 묻힌다.
     *
     * <p>접미사가 붙은 파일({@code 2026-09-01-match-test.json})은 세지 않는다. 접미사는 예약
     * 실행과 이름이 겹치지 않게 하려고 붙이는 것이라, 그 파일이 있어도 그날 실행은 멀쩡히 돈다.
     * <b>이 목록에 접미사 파일이 뜬다면 접미사 규칙 자체가 깨진 것이다.</b>
     */
    private List<AdminBatchStatus.BlockedDate> blockedDates(Path dir, LocalDate today) {
        List<AdminBatchStatus.BlockedDate> blocked = new ArrayList<>();
        addBlocked(blocked, collectJson(dir), today, "");
        addBlocked(blocked, collectJson(dir.resolve(DOCUMENT_SUBDIR)), today, DOCUMENT_SUBDIR + "/");
        blocked.sort((a, b) -> a.date().compareTo(b.date()));
        return blocked;
    }

    private void addBlocked(List<AdminBatchStatus.BlockedDate> out, List<String> names,
                            LocalDate today, String prefix) {
        for (String name : names) {
            var matcher = SCHEDULED_FILE.matcher(name);
            if (!matcher.matches()) {
                continue;
            }
            LocalDate date = LocalDate.parse(matcher.group(1));
            if (date.isAfter(today)) {
                out.add(new AdminBatchStatus.BlockedDate(date, prefix + name));
            }
        }
    }

    /**
     * 폴더의 <b>배치 결과</b> 파일 이름 목록. 폴더가 없으면 빈 목록 — 배포 환경이 그렇다(클래스 주석).
     *
     * <p>{@code _}로 시작하는 파일은 뺀다. 스냅샷 세 종({@code _existing-questions.json} 등)은
     * 배치가 <b>읽는</b> 보조 파일이지 만든 결과가 아니라, 들여오기 이력에도 영원히 안 남는다.
     * 거르지 않으면 이 셋이 매번 "아직 안 들어온 파일"로 떠서 목록이 늘 빨갛다 —
     * <b>늘 켜져 있는 경보는 없는 것과 같다.</b> 규칙은 {@code DraftImportRunner}의 것과 같아야 한다.
     */
    private List<String> collectJson(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .filter(name -> !name.startsWith("_"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            log.warn("생성 결과 폴더를 읽지 못했습니다: {} — {}", dir, e.getMessage());
            return List.of();
        }
    }
}
