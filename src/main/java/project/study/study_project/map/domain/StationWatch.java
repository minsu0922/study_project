package project.study.study_project.map.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 공사 중 역의 알림 신청(V57). 줄은 StationWatchRepository.record가 넣는다 */
@Entity
@Table(name = "station_watch")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StationWatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "topic_id", nullable = false)
    private Long topicId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
