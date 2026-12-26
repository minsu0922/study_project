package project.study.study_project.learningpath.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import project.study.study_project.global.web.SiteMeta;
import project.study.study_project.learningpath.domain.PathKey;
import project.study.study_project.learningpath.service.Course;
import project.study.study_project.learningpath.service.CourseCatalog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 코스 상세 화면의 제목·설명·링크 미리보기를 서버가 넣는다(SR #343). 문서 화면(DocumentPageController)과 같은 방식이다.
 * JS가 바꾸는 제목은 검색 로봇과 메신저 미리보기가 못 읽어, 원본 HTML이 모든 코스에서 "코스"였다.
 */
@Controller
@RequiredArgsConstructor
public class PathPageController {

    private static final Resource TEMPLATE = new ClassPathResource("static/path.html");
    private static final MediaType HTML_UTF8 = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);
    static final String TITLE_MARKER = "<title>코스 — csquiz</title>";
    /** path.html의 기본 설명 줄. 코스를 찾으면 코스 설명으로 갈아 끼운다 */
    static final String DESCRIPTION_PREFIX = "<meta name=\"description\" content=\"";

    private final CourseCatalog catalog;
    private final SiteMeta siteMeta;

    @GetMapping("/path.html")
    public ResponseEntity<String> page(@RequestParam(required = false) String key) throws IOException {
        String template = TEMPLATE.getContentAsString(StandardCharsets.UTF_8);
        Optional<Course> course = key == null ? Optional.empty() : PathKey.parse(key).flatMap(catalog::find);
        if (course.isEmpty()) {
            // 없는 코스도 화면은 준다(JS가 안내 문구를 띄운다). 검색에는 남기지 않는다
            HttpStatus status = key == null ? HttpStatus.OK : HttpStatus.NOT_FOUND;
            String body = key == null ? template
                    : template.replace(TITLE_MARKER, TITLE_MARKER + "\n<meta name=\"robots\" content=\"noindex\">");
            return ResponseEntity.status(status).contentType(HTML_UTF8).body(body);
        }
        return ResponseEntity.ok().contentType(HTML_UTF8).body(apply(template, course.get()));
    }

    private String apply(String template, Course course) {
        String title = SiteMeta.escape(course.title());
        String description = SiteMeta.escape(course.description());
        String head = "<title>" + title + " — csquiz</title>"
                + "\n<meta property=\"og:type\" content=\"website\">"
                + "\n<meta property=\"og:site_name\" content=\"csquiz\">"
                + "\n<meta property=\"og:title\" content=\"" + title + "\">"
                + (description.isEmpty() ? "" : "\n<meta property=\"og:description\" content=\"" + description + "\">")
                + siteMeta.ogTags("/path.html?key=" + SiteMeta.escape(course.key().toString()));
        String html = template.replace(TITLE_MARKER, head);
        if (description.isEmpty()) {
            return html;
        }
        int at = html.indexOf(DESCRIPTION_PREFIX);
        int end = at < 0 ? -1 : html.indexOf("\">", at);
        return end < 0 ? html : html.substring(0, at) + DESCRIPTION_PREFIX + description + html.substring(end);
    }
}
