package project.study.study_project.map.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 역이 열린 때(V57). 줄은 StationOpenRepository.record가 넣는다 */
@Entity
@Table(name = "station_open")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StationOpen {

    @Id
    @Column(name = "station_id")
    private Long stationId;

    /** 장부를 처음 적은 날 이미 열려 있던 역은 null */
    @Column(name = "opened_at")
    private LocalDateTime openedAt;
}
