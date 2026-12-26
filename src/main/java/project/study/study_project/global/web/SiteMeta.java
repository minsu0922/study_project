package project.study.study_project.global.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 링크 미리보기의 og:url·og:image(SR #343). 둘 다 전체 주소여야 메신저가 읽는다.
 * 배포 주소는 {@code site.url}(운영은 SITE_URL)로 받는다. 비어 있으면(로컬) 두 줄 다 넣지 않는다.
 */
@Component
public class SiteMeta {

    static final String IMAGE_PATH = "/images/og.png";

    private final String siteUrl;

    public SiteMeta(@Value("${site.url:}") String siteUrl) {
        this.siteUrl = siteUrl.strip().replaceAll("/+$", "");
    }

    /** @param path 이 화면의 경로와 쿼리. 예: {@code /document.html?slug=tcp}. 이미 HTML 이스케이프한 값 */
    public String ogTags(String path) {
        if (siteUrl.isEmpty()) {
            return "";
        }
        return "\n<meta property=\"og:url\" content=\"" + siteUrl + path + "\">"
                + "\n<meta property=\"og:image\" content=\"" + siteUrl + IMAGE_PATH + "\">"
                + "\n<meta property=\"og:image:width\" content=\"1200\">"
                + "\n<meta property=\"og:image:height\" content=\"630\">";
    }

    /** 메타 태그 속성값에 넣을 글자 */
    public static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
