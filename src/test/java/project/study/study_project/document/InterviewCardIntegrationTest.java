package project.study.study_project.document;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.TestFixtures;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.review.dto.InterviewCardGradeRequest;
import project.study.study_project.review.repository.InterviewCardReviewRepository;
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.review.service.InterviewCardReviewService;
import project.study.study_project.document.service.InterviewCardService;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.user.domain.Role;
import project.study.study_project.global.common.DomainCode;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class InterviewCardIntegrationTest {

    @Autowired
    private InterviewCardService interviewCardService;
    @Autowired
    private AdminDocumentService adminDocumentService;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InterviewCardReviewService reviewService;
    @Autowired
    private InterviewCardReviewRepository reviewRepository;
    @Autowired
    private TestFixtures fixtures;

    @Test
    @DisplayName("공개 문서의 Q 절만 카드로 나오고, 내린 문서와 다른 분야는 빠진다")
    void drawsCardsFromPublicDocumentsOfDomain() {
        String shown = create(TestDomains.DATABASE, "### Q. 보이는 질문?\n\n보이는 답.");
        Long hiddenId = adminDocumentService.create(request(TestDomains.DATABASE, "### Q. 내린 질문?\n\n답.")).id();
        adminDocumentService.setHidden(hiddenId, true);
        create(TestDomains.NETWORK, "### Q. 다른 분야 질문?\n\n답.");

        List<InterviewCard> cards = interviewCardService.draw(TestDomains.DATABASE, 50);

        assertThat(cards).extracting(InterviewCard::question)
                .contains("보이는 질문?").doesNotContain("내린 질문?", "다른 분야 질문?");
        assertThat(cards).filteredOn(c -> c.slug().equals(shown)).singleElement()
                .satisfies(c -> assertThat(c.answerMd()).isEqualTo("보이는 답."));
        assertThat(interviewCardService.domains())
                .anySatisfy(d -> assertThat(d.domain()).isEqualTo(TestDomains.DATABASE.value()));
    }

    @Test
    @DisplayName("장수는 1~50으로 자른다")
    void clampsSize() {
        create(TestDomains.DATABASE, "### Q. 하나?\n\n답.\n\n### Q. 둘?\n\n답.");

        assertThat(interviewCardService.draw(TestDomains.DATABASE, 1)).hasSize(1);
        assertThat(interviewCardService.draw(TestDomains.DATABASE, 0)).hasSize(1);
    }

    @Test
    @DisplayName("비로그인도 카드와 분야 목록을 받는다")
    void openToAnonymous() throws Exception {
        mockMvc.perform(get("/api/interview-cards").param("size", "5")).andExpect(status().isOk());
        mockMvc.perform(get("/api/interview-cards/domains")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("몰랐다를 고른 카드는 다음 날 복습에 나오고, 알았다를 다섯 번 고르면 빠진다")
    void unknownCardClimbsLadderUntilGraduation() {
        Long userId = fixtures.user(Role.USER).getId();
        String slug = create(TestDomains.DATABASE, "### Q. 복습 질문?\n\n복습 답.");
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0);

        reviewService.grade(userId, new InterviewCardGradeRequest(slug, "복습 질문?", false), now);

        assertThat(reviewService.due(userId, now)).isEmpty();
        LocalDateTime tomorrow = now.plusDays(1);
        assertThat(reviewService.due(userId, tomorrow)).extracting(InterviewCard::answerMd).containsExactly("복습 답.");

        for (int i = 0; i < 5; i++) {
            reviewService.grade(userId, new InterviewCardGradeRequest(slug, "복습 질문?", true), tomorrow);
        }
        assertThat(reviewService.due(userId, tomorrow.plusYears(1))).isEmpty();
        assertThat(reviewRepository.findByUserIdAndDocumentSlugAndQuestion(userId, slug, "복습 질문?")).isEmpty();
    }

    @Test
    @DisplayName("복습에 없던 카드를 알았다면 기록하지 않고, 없는 질문은 404로 막는다")
    void knownCardIsNotRecordedAndUnknownQuestionIsRejected() {
        Long userId = fixtures.user(Role.USER).getId();
        String slug = create(TestDomains.DATABASE, "### Q. 아는 질문?\n\n답.");

        reviewService.grade(userId, new InterviewCardGradeRequest(slug, "아는 질문?", true));

        assertThat(reviewRepository.findByUserIdAndDocumentSlugAndQuestion(userId, slug, "아는 질문?")).isEmpty();
        assertThatThrownBy(() -> reviewService.grade(userId, new InterviewCardGradeRequest(slug, "지어낸 질문?", false)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("채점 기록과 복습 목록은 로그인해야 쓴다")
    void reviewNeedsLogin() throws Exception {
        mockMvc.perform(get("/api/me/interview-cards/due")).andExpect(status().isUnauthorized());
    }

    private String create(DomainCode domain, String md) {
        return adminDocumentService.create(request(domain, md)).slug();
    }

    private AdminDocumentRequest request(DomainCode domain, String md) {
        return new AdminDocumentRequest(domain, "카드 테스트 문서", "card-" + UUID.randomUUID(), md, null, List.of("card"));
    }
}
