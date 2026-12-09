package project.study.study_project.notice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestFixtures;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.notice.dto.NoticeDetail;
import project.study.study_project.notice.dto.NoticeRequest;
import project.study.study_project.notice.dto.NoticeSummary;
import project.study.study_project.notice.service.NoticeService;
import project.study.study_project.user.domain.Role;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 공지사항 — 검색 이스케이프, 조회수, 앞뒤 글, 팝업 기간, 권한. */
@SpringBootTest(properties = "ratelimit.enabled=false")
@AutoConfigureMockMvc
@Transactional
class NoticeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestFixtures fixtures;
    @Autowired
    private NoticeService noticeService;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    @Test
    @DisplayName("검색어의 %와 _는 글자 그대로 찾는다")
    void searchEscapesWildcards() {
        noticeService.create(req("점검 100%_" + tag, null, null));
        noticeService.create(req("점검 1000x" + tag, null, null));

        assertThat(noticeService.search("100%_" + tag, 0).content())
                .extracting(NoticeSummary::title).containsExactly("점검 100%_" + tag);
    }

    @Test
    @DisplayName("읽으면 조회수가 1 오르고 앞뒤 글이 붙는다. 관리 조회는 조회수를 올리지 않는다")
    void readCountsAndLinks() {
        Long first = noticeService.create(req("첫째 " + tag, null, null)).id();
        Long second = noticeService.create(req("둘째 " + tag, null, null)).id();

        noticeService.get(first);
        NoticeDetail read = noticeService.read(first);

        assertThat(read.viewCount()).isEqualTo(1);
        assertThat(read.next().id()).isEqualTo(second);
        assertThat(noticeService.read(second).previous().id()).isEqualTo(first);
    }

    @Test
    @DisplayName("팝업은 기간 안인 공지만 나오고, 기간이 반쪽이거나 거꾸로면 거절한다")
    void popupWindow() {
        LocalDateTime now = LocalDateTime.now();
        Long on = noticeService.create(req("팝업 " + tag, now.minusHours(1), now.plusHours(1))).id();
        Long off = noticeService.create(req("지난 " + tag, now.minusDays(2), now.minusDays(1))).id();

        assertThat(noticeService.activePopups()).extracting(NoticeDetail::id).contains(on).doesNotContain(off);
        assertThatThrownBy(() -> noticeService.create(req("반쪽", now, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> noticeService.create(req("거꾸로", now, now.minusHours(1))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("목록은 로그인 없이 보고, 쓰기는 관리자만 한다. 없는 공지는 404다")
    void api() throws Exception {
        mockMvc.perform(get("/api/notices")).andExpect(status().isOk());
        mockMvc.perform(get("/api/notices/popups")).andExpect(status().isOk());
        mockMvc.perform(get("/api/notices/999999999")).andExpect(status().isNotFound());

        String body = "{\"title\":\"API " + tag + "\",\"content\":\"본문\"}";
        mockMvc.perform(post("/api/admin/notices").header("Authorization", fixtures.bearer(Role.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/notices").header("Authorization", fixtures.bearer(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("API " + tag));
    }

    private static NoticeRequest req(String title, LocalDateTime start, LocalDateTime end) {
        return new NoticeRequest(title, "본문", start, end);
    }
}
