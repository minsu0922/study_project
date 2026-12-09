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

    /**
     * 고정한 공지가 먼저, 그 안에서 최신순. q는 SearchKeyword.likePattern 결과이고 null이면 전체다.
     * all이 false면 공개한 공지만 준다(방문자 목록).
     */
    @Query("select n from Notice n where (:all = true or n.published = true)"
            + " and (:q is null or n.title like :q escape '!') order by n.pinned desc, n.id desc")
    Page<Notice> search(@Param("q") String q, @Param("all") boolean all, Pageable pageable);

    List<Notice> findTop3ByPublishedTrueOrderByPinnedDescIdDesc();

    @Query("select n from Notice n where n.published = true"
            + " and n.popupStart <= :now and n.popupEnd >= :now order by n.id desc")
    List<Notice> findActivePopups(@Param("now") LocalDateTime now);

    Optional<Notice> findFirstByPublishedTrueAndIdLessThanOrderByIdDesc(Long id);

    Optional<Notice> findFirstByPublishedTrueAndIdGreaterThanOrderByIdAsc(Long id);

    // 읽은 뒤 더하면 동시에 연 두 사람 중 한 명의 조회가 사라진다. DB에서 더한다.
    // 비공개 공지는 0줄이 되어 404로 이어진다.
    @Modifying(clearAutomatically = true)
    @Query("update Notice n set n.viewCount = n.viewCount + 1 where n.id = :id and n.published = true")
    int incrementViewCount(@Param("id") Long id);
}
