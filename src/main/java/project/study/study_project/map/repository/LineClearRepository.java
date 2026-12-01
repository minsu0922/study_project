package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.map.domain.LineClear;

import java.time.LocalDateTime;
import java.util.List;

public interface LineClearRepository extends JpaRepository<LineClear, Long> {

    /** 이미 있으면 그대로 둔다. 노선에 새 역이 생긴 뒤 다시 다 켜도 처음 켠 때가 남는다 */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO line_clear (user_id, domain, cleared_at) VALUES (:userId, :domain, :clearedAt)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    void record(@Param("userId") Long userId, @Param("domain") String domain,
                @Param("clearedAt") LocalDateTime clearedAt);

    boolean existsByUserIdAndDomain(Long userId, DomainCode domain);

    List<LineClear> findAllByUserIdOrderByClearedAtAscIdAsc(Long userId);
}
