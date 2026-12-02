package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.map.domain.DocumentClear;

import java.time.LocalDateTime;
import java.util.List;

public interface DocumentClearRepository extends JpaRepository<DocumentClear, Long> {

    /**
     * 문제를 다 맞혔는데 아직 기록이 없는 편. 방금 푼 문서만이 아니라 내 문서 전체를 본다 —
     * 이 기능이 나가기 전에 마친 편과, 못 맞힌 문제를 관리자가 숨겨 마친 셈이 된 편도 여기서 걸린다.
     *
     * <p>clearedAt은 문제마다 처음 맞힌 때 가운데 가장 늦은 때다. 제출 1만 건에서 14ms,
     * 기록이 쌓이면 1~2ms다. 기록된 편을 나중에 빼는 쿼리는 18~26ms였다.
     */
    @Query(value = """
            SELECT d.id AS documentId, MAX(f.first_correct) AS clearedAt
            FROM document d
            JOIN problem p ON p.document_slug = d.slug AND p.hidden = FALSE
            LEFT JOIN document_clear c ON c.user_id = :userId AND c.document_id = d.id
            LEFT JOIN (SELECT s.problem_id, MIN(s.submitted_at) AS first_correct
                       FROM submission s
                       WHERE s.user_id = :userId AND s.is_correct = TRUE
                       GROUP BY s.problem_id) f ON f.problem_id = p.id
            WHERE d.hidden = FALSE AND c.id IS NULL
            GROUP BY d.id
            HAVING COUNT(*) = COUNT(f.problem_id)
            """, nativeQuery = true)
    List<Finished> findFinishedWithoutRecord(@Param("userId") Long userId);

    /** 두 창에서 동시에 마쳐도 한 줄만 남는다 — 이유는 UserLearningPathRepository.touch와 같다 */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO document_clear (user_id, document_id, cleared_at)
            VALUES (:userId, :documentId, :clearedAt)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    void record(@Param("userId") Long userId, @Param("documentId") Long documentId,
                @Param("clearedAt") LocalDateTime clearedAt);

    /**
     * 코드 역 가운데 문제를 다 맞혔는데 아직 켠 기록이 없는 역. 문서 역의 쿼리와 같은 방식이다.
     * clearedAt은 문제마다 처음 맞힌 때 가운데 가장 늦은 때다.
     */
    @Query(value = """
            SELECT p.topic_id AS topicId, MAX(f.first_correct) AS clearedAt
            FROM problem p
            LEFT JOIN document_clear c ON c.user_id = :userId AND c.topic_id = p.topic_id
            LEFT JOIN (SELECT s.problem_id, MIN(s.submitted_at) AS first_correct
                       FROM submission s
                       WHERE s.user_id = :userId AND s.is_correct = TRUE
                       GROUP BY s.problem_id) f ON f.problem_id = p.id
            WHERE p.hidden = FALSE AND p.topic_id IS NOT NULL AND c.id IS NULL
            GROUP BY p.topic_id
            HAVING COUNT(*) = COUNT(f.problem_id)
            """, nativeQuery = true)
    List<FinishedCode> findFinishedCodeWithoutRecord(@Param("userId") Long userId);

    /** 코드 역은 편이 없어 마친 때가 곧 켠 때다. 두 창에서 동시에 마쳐도 한 줄만 남는다 */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO document_clear (user_id, topic_id, cleared_at, station_lit_at)
            VALUES (:userId, :topicId, :clearedAt, :clearedAt)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    void recordCode(@Param("userId") Long userId, @Param("topicId") Long topicId,
                    @Param("clearedAt") LocalDateTime clearedAt);

    interface FinishedCode {
        Long getTopicId();

        LocalDateTime getClearedAt();
    }

    List<DocumentClear> findAllByUserId(Long userId);

    /** 지금까지 불을 켠 역 수. 문서가 지워진 줄도 센다 */
    long countByUserIdAndStationLitAtIsNotNull(Long userId);

    interface Finished {
        Long getDocumentId();

        LocalDateTime getClearedAt();
    }
}
