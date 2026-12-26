package project.study.study_project.document.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.document.domain.Document;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.document.repository.DocumentRepository;
import project.study.study_project.document.support.InterviewQuestions;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.global.common.DomainCount;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 면접 질문 카드(docs/learning/36). 카드를 따로 저장하지 않고 요청 때마다 문서 본문에서 자른다.
 * 사본을 두면 문서를 고쳐도 카드는 옛 답을 보여 준다.
 */
@Service
@RequiredArgsConstructor
public class InterviewCardService {

    static final int MAX_SIZE = 50;

    private final DocumentRepository documentRepository;

    /** 분야의 카드를 섞어 {@code size}장까지. {@code domain}이 없으면 모든 분야에서 뽑는다 */
    @Transactional(readOnly = true)
    public List<InterviewCard> draw(DomainCode domain, int size) {
        List<InterviewCard> cards = new ArrayList<>(allCards().stream()
                .filter(c -> domain == null || c.domain().equals(domain.value()))
                .toList());
        Collections.shuffle(cards);
        return cards.subList(0, Math.min(cards.size(), Math.max(1, Math.min(size, MAX_SIZE))));
    }

    /** 카드가 있는 분야와 장수 — 화면이 카드 없는 분야를 고르지 못하게 한다 */
    @Transactional(readOnly = true)
    public List<DomainCount> domains() {
        Map<String, Long> counts = new TreeMap<>();
        allCards().forEach(c -> counts.merge(c.domain(), 1L, Long::sum));
        return counts.entrySet().stream().map(e -> new DomainCount(e.getKey(), e.getValue())).toList();
    }

    // shortcut: 부를 때마다 질문 있는 문서 본문을 전부 읽는다(지금 30편). 수백 편이 되면 캐시를 붙인다
    private List<InterviewCard> allCards() {
        List<InterviewCard> cards = new ArrayList<>();
        for (Document d : documentRepository.findPublicWithInterviewQuestions()) {
            for (var qa : InterviewQuestions.parse(d.getContentMd())) {
                cards.add(new InterviewCard(d.getSlug(), d.getTitle(), d.getDomain().value(),
                        qa.question(), qa.answerMd()));
            }
        }
        return cards;
    }
}
