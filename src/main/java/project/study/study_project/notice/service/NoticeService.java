package project.study.study_project.notice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.common.SearchKeyword;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.notice.domain.Notice;
import project.study.study_project.notice.dto.NoticeDetail;
import project.study.study_project.notice.dto.NoticeRequest;
import project.study.study_project.notice.dto.NoticeSummary;
import project.study.study_project.notice.repository.NoticeRepository;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class NoticeService {

    static final int PAGE_SIZE = 10;

    private final NoticeRepository repository;
    /**
     * 팝업 기간을 재는 시간대. 관리자가 고른 시각은 이 시간대의 벽시계 시각이다.
     * 서버 기본 시간대를 쓰면 UTC 서버에서 팝업이 9시간 어긋난다.
     */
    private final ZoneId zone;

    public NoticeService(NoticeRepository repository,
                         @Value("${notice.time-zone:Asia/Seoul}") ZoneId zone) {
        this.repository = repository;
        this.zone = zone;
    }

    /** 방문자 목록. 공개한 공지만, 고정한 공지가 먼저다. page는 0부터다. */
    public PageResponse<NoticeSummary> search(String q, int page) {
        return search(q, page, false);
    }

    /** 관리 목록. 비공개 공지도 준다. */
    public PageResponse<NoticeSummary> searchAll(String q, int page) {
        return search(q, page, true);
    }

    private PageResponse<NoticeSummary> search(String q, int page, boolean all) {
        return PageResponse.from(repository.search(SearchKeyword.likePattern(q), all,
                PageRequest.of(Math.max(page, 0), PAGE_SIZE)).map(NoticeSummary::from));
    }

    public List<NoticeSummary> recent() {
        return repository.findTop3ByPublishedTrueOrderByPinnedDescIdDesc().stream().map(NoticeSummary::from).toList();
    }

    /** 첫 화면 팝업. 공개했고 지금이 팝업 기간 안인 공지만 준다. */
    public List<NoticeDetail> activePopups() {
        return repository.findActivePopups(LocalDateTime.now(zone)).stream()
                .map(n -> NoticeDetail.of(n, null, null)).toList();
    }

    /** 관리 수정 화면용. 조회수를 올리지 않고 비공개 공지도 준다. */
    public NoticeDetail get(Long id) {
        return NoticeDetail.of(find(id), null, null);
    }

    /** 방문자가 읽을 때 쓴다. 조회수를 1 올린다. 비공개 공지는 없는 공지와 같다. */
    @Transactional
    public NoticeDetail read(Long id) {
        if (repository.incrementViewCount(id) == 0) {
            throw new BusinessException(ErrorCode.NOTICE_001);
        }
        return NoticeDetail.of(find(id),
                repository.findFirstByPublishedTrueAndIdLessThanOrderByIdDesc(id).orElse(null),
                repository.findFirstByPublishedTrueAndIdGreaterThanOrderByIdAsc(id).orElse(null));
    }

    @Transactional
    public NoticeDetail create(NoticeRequest req) {
        validatePopup(req);
        Notice saved = repository.save(new Notice(req.title().strip(), req.content(), req.popupStart(), req.popupEnd(),
                req.pinned(), req.isPublished()));
        return NoticeDetail.of(saved, null, null);
    }

    @Transactional
    public NoticeDetail update(Long id, NoticeRequest req) {
        validatePopup(req);
        Notice notice = find(id);
        notice.update(req.title().strip(), req.content(), req.popupStart(), req.popupEnd(),
                req.pinned(), req.isPublished());
        return NoticeDetail.of(notice, null, null);
    }

    @Transactional
    public void delete(Long id) {
        repository.delete(find(id));
    }

    private Notice find(Long id) {
        return repository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_001));
    }

    static void validatePopup(NoticeRequest req) {
        if ((req.popupStart() == null) != (req.popupEnd() == null)) {
            throw new BusinessException(ErrorCode.NOTICE_002, "팝업 시작과 끝을 모두 고르거나 모두 비워 주세요.");
        }
        if (req.popupStart() != null && !req.popupEnd().isAfter(req.popupStart())) {
            throw new BusinessException(ErrorCode.NOTICE_002, "팝업 끝은 시작보다 뒤여야 해요.");
        }
    }
}
