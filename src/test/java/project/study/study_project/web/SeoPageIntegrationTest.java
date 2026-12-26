package project.study.study_project.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.document.dto.AdminDocumentRequest;
import project.study.study_project.document.service.AdminDocumentService;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 출시 전 검색·공유 준비(SR #343) — 서버가 넣는 제목·미리보기와 robots.txt */
@SpringBootTest(properties = {"ratelimit.enabled=false", "site.url=https://csquiz.test/"})
@AutoConfigureMockMvc
@Transactional
class SeoPageIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AdminDocumentService adminDocumentService;

    @Test
    @DisplayName("첫 화면에 배포 주소로 만든 og:url·og:image가 붙는다")
    void homeHasAbsoluteOgTags() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<meta property=\"og:url\" content=\"https://csquiz.test/\">")))
                .andExpect(content().string(containsString("content=\"https://csquiz.test/images/og.png\"")));
    }

    @Test
    @DisplayName("문서 화면에도 그 문서 주소의 og:url이 붙는다")
    void documentHasOgUrl() throws Exception {
        String slug = "seo-" + UUID.randomUUID();
        adminDocumentService.create(new AdminDocumentRequest(TestDomains.DATABASE, "검색 시험 문서", slug,
                "본문 첫 문장이다.", null, List.of("seo")));

        mockMvc.perform(get("/document.html").param("slug", slug))
                .andExpect(content().string(containsString("content=\"https://csquiz.test/document.html?slug=" + slug + "\"")));
    }

    @Test
    @DisplayName("코스 화면 원본 HTML의 제목이 코스 이름이고, 기본 설명은 하나만 남는다")
    void pathPageHasCourseTitle() throws Exception {
        adminDocumentService.create(new AdminDocumentRequest(TestDomains.DATABASE, "코스 시험 문서",
                "seo-" + UUID.randomUUID(), "본문.", null, List.of("seo")));

        String html = mockMvc.perform(get("/path.html").param("key", "domain:DATABASE"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<title>코스 — csquiz</title>"))))
                .andExpect(content().string(containsString("og:url\" content=\"https://csquiz.test/path.html?key=domain:DATABASE\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(html.split("name=\"description\"", -1)).hasSize(2);
    }

    @Test
    @DisplayName("없는 코스는 404에 noindex")
    void unknownPathIsNotIndexed() throws Exception {
        mockMvc.perform(get("/path.html").param("key", "custom:999999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex")));
    }

    @Test
    @DisplayName("robots.txt는 로그인 없이 열리고 관리 경로를 막는다")
    void robotsBlocksAdmin() throws Exception {
        mockMvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Disallow: /admin/")))
                .andExpect(content().string(containsString("Disallow: /api/admin/")));
    }
}
