package project.study.study_project.domainsetting.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class LineColorsTest {

    @Test
    @DisplayName("안 쓴 번호 가운데 가장 작은 것을 준다")
    void picksSmallestUnused() {
        assertThat(LineColors.next(List.of())).isEqualTo(1);
        assertThat(LineColors.next(List.of(1, 2, 4))).isEqualTo(3);
    }

    @Test
    @DisplayName("다 썼으면 가장 적게 쓴 번호를 다시 준다")
    void reusesLeastUsed() {
        List<Integer> used = new ArrayList<>(IntStream.rangeClosed(1, LineColors.COUNT).boxed().toList());
        assertThat(LineColors.next(used)).isEqualTo(1);
        used.add(1);
        used.add(2);
        assertThat(LineColors.next(used)).isEqualTo(3);
    }
}
