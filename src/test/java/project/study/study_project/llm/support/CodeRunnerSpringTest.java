package project.study.study_project.llm.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 스프링 코드 문제(SR #439) — 실행 장치가 필터·인터셉터를 실제 DispatcherServlet으로 돌리는지. */
class CodeRunnerSpringTest {

    private static final String FILTER_AND_INTERCEPTOR = """
            import jakarta.servlet.*;
            import jakarta.servlet.http.*;
            import java.io.IOException;
            import org.springframework.test.web.servlet.MockMvc;
            import org.springframework.test.web.servlet.setup.MockMvcBuilders;
            import org.springframework.web.bind.annotation.*;
            import org.springframework.web.servlet.HandlerInterceptor;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

            public class Main {
                @RestController
                static class OrderController {
                    @GetMapping("/orders")
                    String list() { System.out.println("controller"); return "ok"; }
                }

                static class LogFilter implements Filter {
                    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
                            throws IOException, ServletException {
                        System.out.println("filter before");
                        chain.doFilter(req, res);
                        System.out.println("filter after");
                    }
                }

                static class AuthInterceptor implements HandlerInterceptor {
                    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
                        System.out.println("preHandle");
                        return %s;
                    }
                    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
                        System.out.println("afterCompletion");
                    }
                }

                public static void main(String[] args) throws Exception {
                    MockMvc mvc = MockMvcBuilders.standaloneSetup(new OrderController())
                            .addFilters(new LogFilter()).addInterceptors(new AuthInterceptor()).build();
                    mvc.perform(get("/orders"));
                }
            }
            """;

    @Test
    @DisplayName("스프링 import가 있으면 스프링 라이브러리로 돌려 필터·인터셉터·컨트롤러 순서를 출력한다")
    void runsSpringFilterAndInterceptor() {
        CodeRunner.Result result = new CodeRunner().run(FILTER_AND_INTERCEPTOR.formatted("true"));

        assertThat(result.finishedCleanly()).as(result.toString()).isTrue();
        assertThat(result.stdout()).isEqualTo("""
                filter before
                preHandle
                controller
                afterCompletion
                filter after""");
    }

    @Test
    @DisplayName("preHandle이 false면 컨트롤러와 afterCompletion이 돌지 않는다 — 문서가 가르치는 동작을 실행으로 확인한다")
    void preHandleFalseStopsController() {
        CodeRunner.Result result = new CodeRunner().run(FILTER_AND_INTERCEPTOR.formatted("false"));

        assertThat(result.stdout()).isEqualTo("""
                filter before
                preHandle
                filter after""");
    }

    @Test
    @DisplayName("스프링 import가 없는 코드는 예전처럼 순수 자바로 돈다")
    void plainJavaUnchanged() {
        assertThat(CodeRunner.usesSpring("public class Main {}")).isFalse();
        assertThat(new CodeRunner().run("""
                public class Main { public static void main(String[] a) { System.out.println(1 + 1); } }
                """).stdout()).isEqualTo("2");
    }
}
