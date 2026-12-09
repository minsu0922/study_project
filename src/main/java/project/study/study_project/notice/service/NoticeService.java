package project.study.study_project.notice.service;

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
import java.util.List;

@Service
@Transactional(readOnly = true)
public class NoticeService {

    static final int PAGE_SIZE = 10;

    private final NoticeRepository repository;

    public NoticeService(NoticeRepository repository) {
        this.repository = repository;
    }

    /** 제목에 q가 든 공지를 최신순으로. page는 0부터다. */
    public PageResponse<NoticeSummary> search(String q, int page) {
        return PageResponse.from(repository.search(SearchKeyword.likePattern(q),
                PageRequest.of(Math.max(page, 0), PAGE_SIZE)).map(NoticeSummary::from));
    }

    public List<NoticeSummary> recent() {
        return repository.findTop3ByOrderByIdDesc().stream().map(NoticeSummary::from).toList();
    }

    /** 첫 화면 팝업. 지금이 팝업 기간 안인 공지만 준다. */
    public List<NoticeDetail> activePopups() {
        return repository.findActivePopups(LocalDateTime.now()).stream()
                .map(n -> NoticeDetail.of(n, null, null)).toList();
    }

    /** 관리 수정 화면용. 조회수를 올리지 않는다. */
    public NoticeDetail get(Long id) {
        return NoticeDetail.of(find(id), null, null);
    }

    /** 방문자가 읽을 때 쓴다. 조회수를 1 올린다. */
    @Transactional
    public NoticeDetail read(Long id) {
        if (repository.incrementViewCount(id) == 0) {
            throw new BusinessException(ErrorCode.NOTICE_001);
        }
        return NoticeDetail.of(find(id),
                repository.findFirstByIdLessThanOrderByIdDesc(id).orElse(null),
                repository.findFirstByIdGreaterThanOrderByIdAsc(id).orElse(null));
    }

    @Transactional
    public NoticeDetail create(NoticeRequest req) {
        validatePopup(req);
        Notice saved = repository.save(new Notice(req.title().strip(), req.content(), req.popupStart(), req.popupEnd()));
        return NoticeDetail.of(saved, null, null);
    }

    @Transactional
    public NoticeDetail update(Long id, NoticeRequest req) {
        validatePopup(req);
        Notice notice = find(id);
        notice.update(req.title().strip(), req.content(), req.popupStart(), req.popupEnd());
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
