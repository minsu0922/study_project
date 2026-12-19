package project.study.study_project.quiz;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.TestDomains;
import project.study.study_project.global.common.Difficulty;
import project.study.study_project.global.common.ProblemType;
import project.study.study_project.quiz.domain.Problem;
import project.study.study_project.quiz.dto.AdminProblemDetail;
import project.study.study_project.quiz.dto.AdminProblemRequest;
import project.study.study_project.quiz.dto.QuizProblemItem;
import project.study.study_project.quiz.dto.QuizSubmitRequest;
import project.study.study_project.quiz.dto.WrongAnswerItem;
import project.study.study_project.quiz.repository.ProblemRepository;
import project.study.study_project.quiz.service.AdminProblemService;
import project.study.study_project.quiz.service.QuizService;
import project.study.study_project.quiz.service.WrongAnswerService;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.repository.UserRepository;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 문제에 딸린 코드(V39)가 등록 → 저장 → 출제·오답노트까지 닿는지 본다.
 * 새 열이 실제 MySQL에 쓰이고 읽히는지는 가짜 저장소로 알 수 없다.
 */
@SpringBootTest
@Transactional
class ProblemCodeIntegrationTest {

    private static final String CODE = """
            Integer a = 127, b = 127;
                System.out.println(a == b);""";

    @Autowired
    private AdminProblemService adminProblemService;
    @Autowired
    private QuizService quizService;
    @Autowired
    private WrongAnswerService wrongAnswerService;
    @Autowired
    private ProblemRepository problemRepository;
    @Autowired
    private UserRepository userRepository;

    private Long userId;

    @BeforeEach
    void setUp() {
        userId = userRepository.save(User.builder()
                .username("code" + UUID.randomUUID().toString().substring(0, 8))
                .passwordHash("bcrypt-not-needed-here")
                .build()).getId();
    }

    private AdminProblemRequest request(String code, String language) {
        return new AdminProblemRequest(TestDomains.NETWORK, Difficulty.BEGINNER, ProblemType.MULTIPLE_CHOICE,
                "코드 문제", "다음 코드의 출력은? " + UUID.randomUUID(), null, "캐시 범위 안이라 같은 객체다.",
                List.of(new AdminProblemRequest.ChoiceItem("true", true),
                        new AdminProblemRequest.ChoiceItem("false", false, "값이 아니라 참조를 견준다는 점만 본 오해다"),
                        new AdminProblemRequest.ChoiceItem("컴파일 오류", false, "오토박싱은 컴파일된다")),
                null, code, language);
    }

    @Test
    @DisplayName("코드는 앞뒤 빈 줄만 걷고 줄 안의 들여쓰기는 그대로 저장하며, 언어를 비우면 java로 본다")
    void storesCodeKeepingIndentation() {
        AdminProblemDetail created = adminProblemService.create(request("\n" + CODE + "\n\n", null));

        assertThat(created.code()).isEqualTo(CODE);
        assertThat(created.codeLanguage()).isEqualTo("java");
        Problem saved = problemRepository.findById(created.id()).orElseThrow();
        assertThat(QuizProblemItem.from(saved).code()).as("출제 응답에도 실린다").isEqualTo(CODE);
    }

    @Test
    @DisplayName("코드를 비워 수정하면 코드와 언어가 함께 지워진다")
    void clearingCodeClearsLanguage() {
        AdminProblemDetail created = adminProblemService.create(request(CODE, "Java"));
        assertThat(created.codeLanguage()).isEqualTo("java");

        AdminProblemDetail updated = adminProblemService.update(created.id(), request("   ", "java"));

        assertThat(updated.code()).isNull();
        assertThat(updated.codeLanguage()).isNull();
    }

    @Test
    @DisplayName("틀린 코드 문제는 오답노트에도 코드와 함께 나온다 — 코드 없이 지문만 보면 무엇을 틀렸는지 모른다")
    void wrongAnswerCarriesCode() {
        AdminProblemDetail created = adminProblemService.create(request(CODE, null));
        Long wrongChoiceId = created.choices().stream().filter(c -> !c.correct()).findFirst().orElseThrow().id();

        quizService.submit(userId, new QuizSubmitRequest(created.id(), String.valueOf(wrongChoiceId)));

        List<WrongAnswerItem> items = wrongAnswerService.getWrongAnswers(userId, null, PageRequest.of(0, 20)).content();
        assertThat(items).singleElement().satisfies(w -> {
            assertThat(w.code()).isEqualTo(CODE);
            assertThat(w.codeLanguage()).isEqualTo("java");
        });
    }

    @Test
    @DisplayName("강조할 줄과 '보기가 코드' 표시를 저장해 출제 응답에 싣고, 코드에 없는 줄은 버린다")
    void storesFocusLineAndCodeChoices() {
        AdminProblemRequest base = request(CODE, null);
        AdminProblemDetail created = adminProblemService.create(new AdminProblemRequest(
                base.domain(), base.difficulty(), base.type(), base.title(), base.question(), base.answer(),
                base.explanation(), base.choices(), null, CODE, null, 2, true));

        assertThat(created.codeFocusLine()).isEqualTo(2);
        assertThat(created.codeChoices()).isTrue();
        QuizProblemItem quiz = QuizProblemItem.from(problemRepository.findById(created.id()).orElseThrow());
        assertThat(quiz.codeFocusLine()).isEqualTo(2);
        assertThat(quiz.codeChoices()).isTrue();

        AdminProblemDetail updated = adminProblemService.update(created.id(), new AdminProblemRequest(
                base.domain(), base.difficulty(), base.type(), base.title(), base.question(), base.answer(),
                base.explanation(), base.choices(), null, CODE, null, 99, null));
        assertThat(updated.codeFocusLine()).as("코드는 2줄이다").isNull();
        assertThat(updated.codeChoices()).isFalse();
    }

    @Test
    @DisplayName("손그림 한 줄 자료는 고른 언어와 상관없이 image로 저장한다")
    void storesProblemFigureAsImage() {
        // 파일은 테스트 리소스(static/images/problems/test-figure.svg)에 있다
        AdminProblemDetail created = adminProblemService.create(
                request("![봉투가 바뀐다](/images/problems/test-figure.svg)", "mermaid"));

        assertThat(created.codeLanguage()).isEqualTo("image");
    }

    @Test
    @DisplayName("손그림 파일이 없으면 저장을 막는다 — 학습 화면에 깨진 그림이 뜬다")
    void rejectsMissingProblemFigure() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> adminProblemService.create(
                        request("![없는 그림](/images/problems/no-such-figure.svg)", null)))
                .isInstanceOf(project.study.study_project.global.exception.BusinessException.class)
                .hasMessageContaining("그림 파일이 없어요");
    }

    @Test
    @DisplayName("코드가 없는 보통 문제는 두 칸이 모두 null이다")
    void plainProblemHasNoCode() {
        AdminProblemDetail created = adminProblemService.create(request(null, null));

        assertThat(created.code()).isNull();
        assertThat(created.codeLanguage()).isNull();
    }
}
