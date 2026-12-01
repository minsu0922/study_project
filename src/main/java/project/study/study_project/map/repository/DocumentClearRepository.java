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
     * <p>clearedAt은 문제마다 처음 맞힌 때 가운데 가장 늦은 때다.
     */
    @Query(value = """
            SELECT d.id AS documentId, MAX(f.first_correct) AS clearedAt
            FROM (SELECT p.id, p.document_slug, MIN(s.submitted_at) AS first_correct
                  FROM submission s JOIN problem p ON p.id = s.problem_id
                  WHERE s.user_id = :userId AND s.is_correct = TRUE
                    AND p.hidden = FALSE AND p.document_slug IS NOT NULL
                  GROUP BY p.id, p.document_slug) f
            JOIN document d ON d.slug = f.document_slug AND d.hidden = FALSE
            JOIN (SELECT document_slug, COUNT(*) AS total
                  FROM problem WHERE hidden = FALSE AND document_slug IS NOT NULL
                  GROUP BY document_slug) t ON t.document_slug = d.slug
            LEFT JOIN document_clear c ON c.user_id = :userId AND c.document_id = d.id
            WHERE c.id IS NULL
            GROUP BY d.id, t.total
            HAVING COUNT(*) = t.total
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

    List<DocumentClear> findAllByUserId(Long userId);

    /** 지금까지 불을 켠 역 수. 문서가 지워진 줄도 센다 */
    long countByUserIdAndStationLitAtIsNotNull(Long userId);

    interface Finished {
        Long getDocumentId();

        LocalDateTime getClearedAt();
    }
}
