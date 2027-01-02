package project.study.study_project.map.service;

/**
 * 코드 연습 노선(설계 2026-12-02-station-admin-code-line). 분야가 아니라서 분야 등록부에 없고 여기에 이름과 색을 둔다.
 * 역은 코드 주제이고, 그 주제의 문제를 다 맞히면 불이 켜진다.
 */
public final class CodeLine {

    /** 노선 코드. 분야 코드와 겹치지 않는다. 화면 주소(#JAVA_CODE-역번호)에도 써서 이름을 바꿔도 그대로 둔다 */
    public static final String CODE = "JAVA_CODE";
    public static final String LABEL = "코드 연습";
    /** 노선 색 번호(CSS --line-10). 지금 켜진 분야는 이 번호를 쓰지 않는다 */
    public static final int COLOR_NO = 10;

    private CodeLine() {
    }
}
