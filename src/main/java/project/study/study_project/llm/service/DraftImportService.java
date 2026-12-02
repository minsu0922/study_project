package project.study.study_project.llm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import project.study.study_project.llm.support.FileFormats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.common.Texts;
import project.study.study_project.llm.client.CodeProblem;
import project.study.study_project.llm.client.ProblemReview;
import project.study.study_project.llm.domain.GeneratedProblemDraft;
import project.study.study_project.llm.domain.ImportedDraftFile;
import project.study.study_project.llm.dto.DraftAiFinding;
import project.study.study_project.llm.dto.GeneratedBatchFile;
import project.study.study_project.llm.domain.TopicKind;
import project.study.study_project.llm.repository.GeneratedProblemDraftRepository;
import project.study.study_project.llm.repository.ImportedDraftFileRepository;
import project.study.study_project.llm.repository.TopicQueueItemRepository;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.domainsetting.support.DomainCatalog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 생성 결과 파일 한 개를 검수 대기 초안으로 흡수한다 — docs/14.
 *
 * <p>GitHub Actions가 저장소에 커밋해 둔 {@code generated/YYYY-MM-DD.json}이 여기로 들어와
 * {@code generated_problem_draft}의 PENDING 행이 된다. 그 뒤로는 관리자 검수 화면이
 * 전과 <b>완전히 똑같이</b> 동작한다 — 초안이 어디서 왔는지 화면은 알 필요가 없다.
 *
 * <p><b>파일 하나가 곧 트랜잭션 하나</b>인 이유: 초안 저장과 "흡수 완료" 기록이 반드시 함께
 * 성공하거나 함께 실패해야 한다. 둘이 갈라지면 초안만 저장되고 기록이 없어 다음 부팅에서
 * 같은 문제가 또 들어오거나(중복), 기록만 남고 초안이 없어 그날 문제가 통째로 증발한다.
 * 여러 파일을 한 트랜잭션으로 묶지 않는 이유는 반대다 — 3일 치 중 하루가 깨졌다고
 * 나머지 이틀까지 롤백되면 손해다(파일 단위 부분 성공).
 *
 * <p><b>파일을 신뢰하지 않는다</b>: 커밋된 JSON은 사람이 손으로 고칠 수 있으므로
 * {@link LlmProblemService#saveDrafts}의 규약 검증을 반드시 거친다. 관리자 버튼으로 만든
 * 문제와 같은 문을 통과하는 것이 이 설계의 핵심이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftImportService {

    private final LlmProblemService llmProblemService;
    private final ImportedDraftFileRepository importedFileRepository;
    private final ObjectMapper objectMapper;
    /** 분야 존재 확인용(5번 작업) — 아래 {@link #importFile} 주석의 "등록되지 않은 분야" 문단 참고. */
    private final DomainCatalog domainCatalog;
    private final TopicQueueItemRepository topicRepository;
    private final ProblemRepository problemRepository;
    private final GeneratedProblemDraftRepository draftRepository;

    /**
     * 파일 하나를 읽어 초안으로 저장하고 흡수 이력을 남긴다.
     *
     * <p>초안이 0건이어도 이력은 남긴다(V7 주석): 모델이 규약을 다 어겨 한 문제도 못 건진 파일을
     * 매 부팅마다 다시 읽고 다시 버리는 낭비를 막기 위해서다.
     *
     * @return 저장된 초안 수
     * @throws IOException              파일이 깨졌거나 형식이 다를 때 — 호출자가 그 파일만 건너뛴다
     * @throws IllegalArgumentException 필수 항목(분야·난이도·유형)이 비었을 때
     */
    // IOException은 검사 예외라 기본값으로는 롤백하지 않는다. 반쯤 저장하고 이력 없이 커밋하면
    // 다음 부팅에 같은 파일을 다시 들여와 초안이 겹친다
    @Transactional(rollbackFor = IOException.class)
    public int importFile(Path file) throws IOException {
        GeneratedBatchFile batch = FileFormats.read(objectMapper, file, FileFormats.Kind.BATCH_PROBLEMS, GeneratedBatchFile.class);

        // 손으로 편집됐거나 형식이 바뀐 파일을 조용히 통과시키지 않는다.
        // 여기서 예외를 던지면 이력이 남지 않아 파일을 고친 뒤 다음 부팅에 다시 시도된다(의도된 동작).
        if (batch.domain() == null || batch.difficulty() == null || batch.type() == null) {
            throw new IllegalArgumentException("분야·난이도·유형이 모두 있어야 합니다: " + file.getFileName());
        }
        DraftFileChecks.requireRegisteredDomain(domainCatalog, batch.domain(), file);
        List<?> problems = batch.problems();
        if (problems == null || problems.isEmpty()) {
            throw new IllegalArgumentException("문제 목록이 비어 있습니다: " + file.getFileName());
        }

        String model = DraftFileChecks.modelOf(batch.model());

        // documentSlug는 2단계에서 추가된 필드라 옛 파일에는 없다 — Jackson이 null로 채우고
        // 그대로 초안에 기록된다. "근거 문서 없이 만든 문제"와 같은 값이므로 특별 취급이 필요 없다.
        List<GeneratedProblemDraft> drafts;
        if (batch.codeParts() == null) {
            drafts = llmProblemService.saveDrafts(
                    batch.domain(), batch.difficulty(), batch.type(), batch.problems(), model,
                    batch.documentSlug());
            if (batch.reviewFindings() != null) {
                attachAiFindings(batch, drafts);
            }
        } else {
            Map<Integer, GeneratedProblemDraft> byIndex = saveCodeDrafts(batch, model);
            drafts = new ArrayList<>(byIndex.values());
            if (batch.reviewFindings() != null) {
                attachCodeFindings(batch, byIndex);
            }
        }

        String filename = file.getFileName().toString();
        importedFileRepository.save(ImportedDraftFile.of(filename, drafts.size()));

        int skipped = batch.problems().size() - drafts.size();
        if (skipped > 0) {
            // 걸러진 문제가 있으면 눈에 띄게 남긴다 — 프롬프트를 손볼 신호다
            log.warn("초안 흡수: {} — {}건 저장, {}건은 규약 위반으로 제외", filename, drafts.size(), skipped);
        } else {
            log.info("초안 흡수: {} — {}건 저장 ({} × {})",
                    filename, drafts.size(), batch.domain(), batch.difficulty());
        }
        return drafts.size();
    }

    /**
     * 코드 문제는 한 건씩 저장한다. 그래야 어느 문제가 어느 초안이 됐는지 번호로 안다.
     *
     * <p>지적처럼 질문 문장으로 짝지을 수 없다. 코드 문제는 "다음 코드를 실행했을 때 출력되는 것은?"처럼
     * 질문이 서로 같은 일이 흔하다. 코드가 엉뚱한 문제에 붙으면 정답이 틀린 문제가 된다.
     */
    private Map<Integer, GeneratedProblemDraft> saveCodeDrafts(GeneratedBatchFile batch, String model) {
        Map<Integer, CodeProblem.Part> byIndex = new HashMap<>();
        for (CodeProblem.Part part : batch.codeParts()) {
            if (part != null) {
                byIndex.put(part.problemIndex(), part);
            }
        }
        Long topicId = codeTopicId(batch);
        Map<Integer, GeneratedProblemDraft> drafts = new LinkedHashMap<>();
        for (int i = 0; i < batch.problems().size(); i++) {
            CodeProblem.Part part = byIndex.get(i);
            if (part == null || part.code() == null || part.code().isBlank()) {
                // 코드 없는 코드 문제는 풀 수 없다. 지문만 들여오느니 버린다
                log.warn("초안 흡수: 코드가 딸리지 않은 코드 문제를 버림 — {}번", i + 1);
                continue;
            }
            for (GeneratedProblemDraft draft : llmProblemService.saveDrafts(
                    batch.domain(), batch.difficulty(), batch.type(), List.of(batch.problems().get(i)), model,
                    batch.documentSlug())) {
                draft.attachCode(part);
                draft.linkTopic(topicId);
                drafts.put(i, draft);
            }
        }
        return drafts;
    }

    /** 파일의 codeTopic과 글자가 같은 코드 주제. 대기열에 없으면 null — 역 없는 코드 문제가 된다 */
    private Long codeTopicId(GeneratedBatchFile batch) {
        String topic = Texts.trimToNull(batch.codeTopic());
        return topic == null ? null : topicRepository.findFirstByKindAndDomainAndTopic(TopicKind.CODE, batch.domain(), topic)
                .map(t -> t.getId()).orElse(null);
    }

    /**
     * 이미 들여온 코드 문제와 초안에 코드 주제를 잇는다(V58 전에 들어온 것). 이미 이은 줄은 건드리지 않는다.
     * 코드가 같으면 같은 문제로 본다. 코드 문제는 질문 문장이 서로 겹쳐 질문으로는 짝지을 수 없다.
     *
     * @return 이은 문제 수
     */
    @Transactional
    public int linkCodeTopics(Path file) throws IOException {
        GeneratedBatchFile batch = FileFormats.read(objectMapper, file, FileFormats.Kind.BATCH_PROBLEMS, GeneratedBatchFile.class);
        if (batch.codeParts() == null || batch.domain() == null) {
            return 0;
        }
        Long topicId = codeTopicId(batch);
        if (topicId == null) {
            return 0;
        }
        int linked = 0;
        for (CodeProblem.Part part : batch.codeParts()) {
            if (part != null && part.code() != null && !part.code().isBlank()) {
                linked += problemRepository.linkCodeTopic(batch.domain(), part.code(), topicId);
                draftRepository.linkCodeTopic(batch.domain(), part.code(), topicId);
            }
        }
        return linked;
    }

    /** 코드 문제의 지적은 번호로 붙인다. 저장도 번호로 짝지었고, 질문 문장은 문제끼리 겹친다. */
    private void attachCodeFindings(GeneratedBatchFile batch, Map<Integer, GeneratedProblemDraft> byIndex)
            throws IOException {
        Map<Integer, List<DraftAiFinding>> findings = new HashMap<>();
        for (ProblemReview.Finding finding : batch.reviewFindings()) {
            if (finding == null || finding.type() == null) {
                continue;
            }
            findings.computeIfAbsent(finding.problemIndex(), i -> new ArrayList<>())
                    .add(new DraftAiFinding(finding.type(), finding.message(), finding.detail(), finding.suggestion()));
        }
        for (Map.Entry<Integer, GeneratedProblemDraft> entry : byIndex.entrySet()) {
            entry.getValue().recordAiFindings(objectMapper.writeValueAsString(
                    findings.getOrDefault(entry.getKey(), List.of())));
        }
    }

    /**
     * 파일의 AI 검수 지적을 초안마다 나눠 붙인다(docs/22 §6 2단계).
     *
     * <p><b>번호가 아니라 지문으로 짝짓는다.</b> 지적의 {@code problemIndex}는 파일 안 위치인데,
     * {@code saveDrafts}가 규약을 어긴 문제를 빼면 초안 목록의 위치가 밀린다. 번호로 붙이면
     * 3번의 지적이 4번 초안에 달린다.
     *
     * <p>검수를 돌린 파일이면 지적이 없는 초안에도 빈 목록을 적는다 — "AI가 봤고 지적이 없다"를
     * "검수를 안 돌렸다"(null)와 가르기 위해서다. 범위를 벗어난 번호는 손으로 고친 파일에서만
     * 나오므로 그 지적만 버린다. 지적 때문에 문제까지 못 들여오면 손해가 더 크다.
     */
    private void attachAiFindings(GeneratedBatchFile batch, List<GeneratedProblemDraft> drafts)
            throws IOException {
        DraftAiFinding.Grouped grouped = DraftAiFinding.groupByQuestion(batch.problems(), batch.reviewFindings());
        grouped.dropped().forEach(f -> log.warn("초안 흡수: 짝을 찾을 수 없는 AI 검수 지적을 버림 — {}", f));
        for (GeneratedProblemDraft draft : drafts) {
            draft.recordAiFindings(objectMapper.writeValueAsString(grouped.of(draft.getQuestion())));
        }
    }
}
