package project.study.study_project.global.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SiteMetaTest {

    @Test
    @DisplayName("배포 주소가 비면 og 주소 태그를 넣지 않는다")
    void emptyWhenNoSiteUrl() {
        assertThat(new SiteMeta(" ").ogTags("/")).isEmpty();
    }

    @Test
    @DisplayName("주소 끝의 / 는 떼고 경로를 붙인다")
    void joinsWithoutDoubleSlash() {
        assertThat(new SiteMeta("https://a.test//").ogTags("/path.html?key=x"))
                .contains("content=\"https://a.test/path.html?key=x\"")
                .contains("content=\"https://a.test/images/og.png\"");
    }
}
