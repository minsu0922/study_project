package project.study.study_project.global.web;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 첫 화면에 og:url·og:image를 넣어 내보낸다(SR #343). 나머지는 index.html 그대로다.
 * 정적 파일로 두면 배포 주소를 알 수 없어 미리보기 그림이 안 뜬다.
 */
@Controller
@RequiredArgsConstructor
public class HomePageController {

    private static final Resource TEMPLATE = new ClassPathResource("static/index.html");
    /** index.html의 이 줄 뒤에 붙인다. 문구를 바꾸면 여기도 바꾼다(HomePageIntegrationTest가 잡는다) */
    static final String ANCHOR = "<meta property=\"og:type\" content=\"website\">";

    private final SiteMeta siteMeta;

    @GetMapping({"/", "/index.html"})
    public ResponseEntity<String> home() throws IOException {
        String html = TEMPLATE.getContentAsString(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(html.replace(ANCHOR, ANCHOR + siteMeta.ogTags("/")));
    }
}
