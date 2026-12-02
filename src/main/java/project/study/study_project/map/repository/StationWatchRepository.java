package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.map.domain.StationWatch;

import java.time.LocalDateTime;
import java.util.List;

public interface StationWatchRepository extends JpaRepository<StationWatch, Long> {

    /** 두 번 눌러도 한 줄만 남는다 */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT IGNORE INTO station_watch (user_id, topic_id, created_at) VALUES (:userId, :topicId, :at)",
            nativeQuery = true)
    void record(@Param("userId") Long userId, @Param("topicId") Long topicId, @Param("at") LocalDateTime at);

    @Query("select w.topicId from StationWatch w where w.userId = :userId")
    List<Long> topicIdsOf(@Param("userId") Long userId);

    @Query("select w.userId from StationWatch w where w.topicId = :topicId")
    List<Long> userIdsOf(@Param("topicId") Long topicId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from StationWatch w where w.topicId = :topicId")
    void deleteAllByTopic(@Param("topicId") Long topicId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from StationWatch w where w.userId = :userId and w.topicId = :topicId")
    void delete(@Param("userId") Long userId, @Param("topicId") Long topicId);

    @Query("select count(d) > 0 from Document d where d.topicId = :topicId and d.hidden = false")
    boolean hasPublicDocument(@Param("topicId") Long topicId);
}
