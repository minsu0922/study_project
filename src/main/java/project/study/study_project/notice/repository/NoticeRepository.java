package project.study.study_project.notice.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import project.study.study_project.notice.domain.Notice;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    /** q는 SearchKeyword.likePattern 결과다. null이면 전체다. */
    @Query("select n from Notice n where :q is null or n.title like :q escape '!' order by n.id desc")
    Page<Notice> search(@Param("q") String q, Pageable pageable);

    List<Notice> findTop3ByOrderByIdDesc();

    @Query("select n from Notice n where n.popupStart <= :now and n.popupEnd >= :now order by n.id desc")
    List<Notice> findActivePopups(@Param("now") LocalDateTime now);

    Optional<Notice> findFirstByIdLessThanOrderByIdDesc(Long id);

    Optional<Notice> findFirstByIdGreaterThanOrderByIdAsc(Long id);

    // 읽은 뒤 더하면 동시에 연 두 사람 중 한 명의 조회가 사라진다. DB에서 더한다.
    @Modifying(clearAutomatically = true)
    @Query("update Notice n set n.viewCount = n.viewCount + 1 where n.id = :id")
    int incrementViewCount(@Param("id") Long id);
}
