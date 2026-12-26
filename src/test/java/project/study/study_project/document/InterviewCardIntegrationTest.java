package project.study.study_project.document;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.document.dto.InterviewCard;
import project.study.study_project.document.service.AdminDocumentService;
import project.study.study_project.document.service.InterviewCardService;
import project.study.study_project.global.common.DomainCode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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

    private String create(DomainCode domain, String md) {
        return adminDocumentService.create(request(domain, md)).slug();
    }

    private AdminDocumentRequest request(DomainCode domain, String md) {
        return new AdminDocumentRequest(domain, "카드 테스트 문서", "card-" + UUID.randomUUID(), md, null, List.of("card"));
    }
}
