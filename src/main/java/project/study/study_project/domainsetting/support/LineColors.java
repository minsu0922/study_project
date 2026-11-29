package project.study.study_project.domainsetting.support;

import java.util.Collection;

/** 노선도의 노선 색 번호. 색 값은 CSS 변수 {@code --line-1}~{@code --line-16}에 있다. */
public final class LineColors {

    /** 늘리면 CSS 변수도 같은 수만큼 늘려야 한다. */
    public static final int COUNT = 16;

    private LineColors() {
    }

    /** 가장 적게 쓴 번호 가운데 가장 작은 것. 안 쓴 번호가 있으면 저절로 그것이 먼저다. */
    public static int next(Collection<Integer> used) {
        int[] counts = new int[COUNT + 1];
        for (int no : used) {
            if (isValid(no)) {
                counts[no]++;
            }
        }
        int best = 1;
        for (int no = 2; no <= COUNT; no++) {
            if (counts[no] < counts[best]) {
                best = no;
            }
        }
        return best;
    }

    public static boolean isValid(int no) {
        return no >= 1 && no <= COUNT;
    }
}
