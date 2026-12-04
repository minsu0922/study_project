package project.study.study_project.llm.support;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 앞서 만든 개념편에서 다음 개념편에 넘길 재료를 꺼낸다(설계 2026-12-03 6.2).
 *
 * <p>개념편 프롬프트는 같은 노선 앞 역이 이미 정의한 용어를 다시 세지 않고, 다른 역이 쓴 비유와
 * 「직접 확인」 화면을 피한다. 본문 전체를 넘기면 역이 늘수록 입력이 커지므로 세 가지만 꺼낸다.
 */
public final class ConceptMaterials {

    /** 「개념 정의」의 새 용어 목록 줄: {@code - **용어(영어, 뜻)** — 설명} */
    private static final Pattern TERM_LINE = Pattern.compile("(?m)^-\\s+\\*\\*(.+?)\\*\\*\\s*—");
    private static final Pattern FIGURE_REQUEST = Pattern.compile("(?m)^\\s*%%\\s*손그림:\\s*(.+?)\\s*$");
    private static final Pattern PREPARE_LINE = Pattern.compile("(?m)^\\s*(준비물:.+?)\\s*$");
    private static final Pattern FIRST_NUMBERED = Pattern.compile("(?m)^\\s*1\\.\\s+(.+?)\\s*$");

    static final String DEFINITION_SECTION = "## 개념 정의";
    static final String CHECK_SECTION = "## 직접 확인";

    private ConceptMaterials() {
    }

    /**
     * 앞서 만든 개념편 한 편의 재료.
     *
     * @param station  노선도 역 번호 — 「선행 개념」의 "(N단계)"
     * @param title    그 개념편 제목
     * @param terms    「개념 정의」에서 새로 정의한 용어
     * @param metaphor 「개념 정의」 첫 손그림 요청. 그 글이 세운 비유다
     * @param screen   「직접 확인」에서 고른 화면이나 준비물
     */
    public record Material(int station, String title, List<String> terms, String metaphor, String screen) {
    }

    public static Material of(int station, String title, String contentMd) {
        String definition = section(contentMd, DEFINITION_SECTION);
        String check = section(contentMd, CHECK_SECTION);
        return new Material(station, title, terms(definition), first(FIGURE_REQUEST, definition), screen(check));
    }

    static List<String> terms(String definition) {
        List<String> terms = new ArrayList<>();
        if (definition == null) {
            return terms;
        }
        Matcher m = TERM_LINE.matcher(definition);
        while (m.find()) {
            terms.add(m.group(1).strip());
        }
        return terms;
    }

    /** 손으로 해 보기면 준비물 줄을, 화면 읽기면 여는 방법의 첫 줄을 쓴다 */
    static String screen(String check) {
        String prepare = first(PREPARE_LINE, check);
        return prepare != null ? prepare : first(FIRST_NUMBERED, check);
    }

    /** 절 이름으로 시작하는 {@code ## } 제목부터 다음 {@code ## } 제목 앞까지. 절 이름 뒤의 "— 한 줄"은 상관없다 */
    static String section(String contentMd, String heading) {
        if (contentMd == null) {
            return null;
        }
        Matcher start = Pattern.compile("(?m)^" + Pattern.quote(heading) + ".*$").matcher(contentMd);
        if (!start.find()) {
            return null;
        }
        Matcher next = Pattern.compile("(?m)^## ").matcher(contentMd);
        int end = next.find(start.end()) ? next.start() : contentMd.length();
        return contentMd.substring(start.end(), end);
    }

    private static String first(Pattern pattern, String text) {
        if (text == null) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }
}
