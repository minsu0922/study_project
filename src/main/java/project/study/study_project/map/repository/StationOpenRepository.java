package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.map.domain.StationOpen;

import java.time.LocalDateTime;

public interface StationOpenRepository extends JpaRepository<StationOpen, Long> {

    /**
     * 두 요청이 같은 역을 동시에 적어도 한 줄만 남는다. 넣었으면 1, 이미 있으면 0이다.
     * ON DUPLICATE KEY UPDATE는 드라이버 기본값(useAffectedRows=false)에서 이미 있어도 1을 돌려줘 쓰지 않는다
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT IGNORE INTO station_open (station_id, opened_at) VALUES (:stationId, :openedAt)",
            nativeQuery = true)
    int record(@Param("stationId") Long stationId, @Param("openedAt") LocalDateTime openedAt);
}
