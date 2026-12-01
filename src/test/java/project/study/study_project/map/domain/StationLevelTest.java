package project.study.study_project.map.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class StationLevelTest {

    @ParameterizedTest
    @CsvSource({"0,APPRENTICE", "1,ASSISTANT", "4,ASSISTANT", "5,DRIVER", "14,DRIVER", "15,CHIEF", "99,CHIEF"})
    @DisplayName("불을 켠 역 수로 레벨이 정해진다")
    void levelFollowsLitStations(long lit, StationLevel expected) {
        assertThat(StationLevel.of(lit)).isEqualTo(expected);
    }

    @Test
    @DisplayName("다음 레벨에 필요한 역 수를 알려 주고 마지막 레벨은 null이다")
    void nextLevel() {
        assertThat(StationLevel.APPRENTICE.nextAt()).isEqualTo(1);
        assertThat(StationLevel.DRIVER.nextAt()).isEqualTo(15);
        assertThat(StationLevel.CHIEF.nextAt()).isNull();
    }
}
