package project.study.study_project.inquiry;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestFixtures;
import project.study.study_project.inquiry.repository.InquiryRepository;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 문의를 보내고, 답하고, 알림을 받는 길을 실제 요청으로 본다. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class InquiryIntegrationTest {

    private static final String MINE = "/api/me/inquiries";
    private static final String ADMIN = "/api/admin/inquiries";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private InquiryRepository inquiryRepository;
    @Autowired
    private EntityManager em;

    @Test
    @DisplayName("비로그인은 보낼 수 없고, 문의함은 관리자만 본다")
    void accessRules() throws Exception {
        mockMvc.perform(post(MINE).contentType("application/json").content(body("ETC", "안녕하세요")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(ADMIN).header("Authorization", fixtures.bearer(Role.USER)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ADMIN + "/1/answer").header("Authorization", fixtures.bearer(Role.USER))
                        .contentType("application/json").content("{\"answer\":\"답\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("종류가 없거나, 내용이 비었거나, 1,000자를 넘으면 400")
    void validates() throws Exception {
        String token = fixtures.bearer(Role.USER);
        mockMvc.perform(post(MINE).header("Authorization", token).contentType("application/json")
                .content("{\"body\":\"내용\"}")).andExpect(status().isBadRequest());
        send(token, "ETC", "   ").andExpect(status().isBadRequest());
        send(token, "ETC", "가".repeat(1001)).andExpect(status().isBadRequest());
        send(token, "ETC", "가".repeat(1000)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("보낸 문의는 나만 본다")
    void onlyMine() throws Exception {
        String mine = fixtures.bearer(Role.USER);
        send(mine, "SUGGESTION", " 북마크만 모아 풀고 싶어요 ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.categoryLabel").value("건의"))
                .andExpect(jsonPath("$.data.body").value("북마크만 모아 풀고 싶어요"));

        mockMvc.perform(get(MINE).header("Authorization", mine))
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get(MINE).header("Authorization", fixtures.bearer(Role.USER)))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    @DisplayName("답하면 답할 것에서 빠지고, 이용자에게 답과 알림이 간다")
    void answerReachesUser() throws Exception {
        User user = fixtures.user(Role.USER);
        String token = fixtures.bearer(user);
        String admin = fixtures.bearer(Role.ADMIN);
        int id = idOf(send(token, "ACCOUNT", "닉네임을 바꿔도 되나요?"));
        long pending = inquiryRepository.countByAnsweredAtIsNull();

        answer(admin, id, "네, 바꿔도 돼요.").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(user.getUsername()));

        assertThat(inquiryRepository.countByAnsweredAtIsNull()).isEqualTo(pending - 1);
        mockMvc.perform(get(ADMIN).header("Authorization", admin))
                .andExpect(jsonPath("$.data.content[*].id", not(hasItem(id))));
        mockMvc.perform(get(ADMIN + "?answered=true").header("Authorization", admin))
                .andExpect(jsonPath("$.data.content[*].id", hasItem(id)));
        mockMvc.perform(get(MINE).header("Authorization", token))
                .andExpect(jsonPath("$.data.content[0].answer").value("네, 바꿔도 돼요."));
        mockMvc.perform(get("/api/me/notifications").header("Authorization", token))
                .andExpect(jsonPath("$.data.content[0].type").value("INQUIRY_ANSWERED"))
                .andExpect(jsonPath("$.data.content[0].link").value("/inquiry.html#inquiry-" + id));
    }

    @Test
    @DisplayName("두 번 답하면 409, 없는 문의면 404")
    void answerOnlyOnce() throws Exception {
        String admin = fixtures.bearer(Role.ADMIN);
        int id = idOf(send(fixtures.bearer(Role.USER), "ETC", "질문"));
        answer(admin, id, "답").andExpect(status().isOk());
        answer(admin, id, "또 답").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INQUIRY_002"));
        answer(admin, 999_999_999, "답").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("INQUIRY_001"));
    }

    /** 탈퇴한 사람의 문의가 남으면 관리 콘솔 목록이 작성자를 못 찾아 통째로 실패한다. */
    @Test
    @DisplayName("탈퇴하면 보낸 문의도 지워진다")
    void withdrawDeletesInquiries() throws Exception {
        String token = fixtures.bearer(Role.USER);
        int id = idOf(send(token, "ETC", "질문"));
        em.flush();
        mockMvc.perform(delete("/api/me").header("Authorization", token).contentType("application/json")
                .content("{\"password\":\"" + TestFixtures.PASSWORD + "\"}")).andExpect(status().isOk());
        em.flush();
        em.clear();
        assertThat(inquiryRepository.existsById((long) id)).isFalse();
    }

    private ResultActions send(String token, String category, String text) throws Exception {
        return mockMvc.perform(post(MINE).header("Authorization", token)
                .contentType("application/json").content(body(category, text)));
    }

    private ResultActions answer(String token, int id, String text) throws Exception {
        return mockMvc.perform(post(ADMIN + "/" + id + "/answer").header("Authorization", token)
                .contentType("application/json").content("{\"answer\":\"" + text + "\"}"));
    }

    private int idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
    }

    private String body(String category, String text) {
        return "{\"category\":\"%s\",\"body\":\"%s\"}".formatted(category, text);
    }
}
