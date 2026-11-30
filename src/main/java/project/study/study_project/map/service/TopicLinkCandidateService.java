package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import project.study.study_project.llm.client.TopicLinkFinder;
import project.study.study_project.map.service.TopicLinkService.CandidateInput;

import java.util.List;

/**
 * 이어지는 주제 후보 찾기 — 재료를 읽고, 모델을 부르고, 저장한다.
 *
 * <p>모델을 부르는 동안 DB 연결을 쥐고 있지 않으려고 트랜잭션을 앞뒤로 나눴다.
 * 같은 빈 안에서 나누면 {@code @Transactional}이 안 걸려 클래스를 따로 뒀다.
 */
@Service
@RequiredArgsConstructor
public class TopicLinkCandidateService {

    private final TopicLinkService linkService;
    private final TopicLinkFinder finder;

    /** @param asked 물어본 주제 수. 0이면 확인 전 주제가 없어 모델을 부르지 않았다 */
    public record Outcome(int asked, int saved) {
    }

    public Outcome find() {
        CandidateInput input = linkService.candidateInput();
        if (input.targetIds().isEmpty()) {
            return new Outcome(0, 0);
        }
        List<TopicLinkFinder.Suggestion> suggestions =
                finder.find(input.topics(), input.targetIds(), input.decided(), TopicLinkService.MAX_PER_TOPIC);
        return new Outcome(input.targetIds().size(), linkService.saveCandidates(input, suggestions));
    }
}
