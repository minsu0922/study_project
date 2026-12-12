package project.study.study_project.inquiry.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.global.response.PageResponse;
import project.study.study_project.inquiry.domain.Inquiry;
import project.study.study_project.inquiry.dto.AdminInquiryItem;
import project.study.study_project.inquiry.dto.InquiryItem;
import project.study.study_project.inquiry.dto.InquiryRequest;
import project.study.study_project.inquiry.repository.InquiryRepository;
import project.study.study_project.notification.domain.NotificationType;
import project.study.study_project.notification.service.NotificationService;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.repository.UserRepository;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 문의를 받고 답한다(SR #150). */
@Slf4j
@Service
@RequiredArgsConstructor
public class InquiryService {

    private final InquiryRepository inquiryRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    /** {@code @RequiresActiveUser}를 붙이지 않는다. 정지된 사람이 까닭을 물을 곳은 여기뿐이다. */
    @Transactional
    public InquiryItem send(Long userId, InquiryRequest request) {
        Inquiry saved = inquiryRepository.save(
                Inquiry.of(userId, request.category(), request.body().strip(), LocalDateTime.now()));
        log.info("문의 접수: id={} category={}", saved.getId(), saved.getCategory());
        return InquiryItem.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<InquiryItem> mine(Long userId, Pageable pageable) {
        return PageResponse.from(inquiryRepository.findByUserIdOrderByIdDesc(userId, pageable)
                .map(InquiryItem::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminInquiryItem> list(boolean answered, Pageable pageable) {
        Page<Inquiry> page = answered
                ? inquiryRepository.findByAnsweredAtIsNotNullOrderByAnsweredAtDesc(pageable)
                : inquiryRepository.findByAnsweredAtIsNullOrderByIdAsc(pageable);
        Map<Long, User> users = userRepository
                .findAllById(page.getContent().stream().map(Inquiry::getUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return PageResponse.from(page.map(i -> AdminInquiryItem.of(i, users.get(i.getUserId()))));
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return inquiryRepository.countByAnsweredAtIsNull();
    }

    /** 답은 한 번만 보낸다. 알림이 이미 나가서 고쳐도 이용자는 바뀐 줄 모른다. */
    @Transactional
    public AdminInquiryItem answer(Long id, String answer) {
        Inquiry inquiry = inquiryRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.INQUIRY_001));
        if (inquiry.isAnswered()) {
            throw new BusinessException(ErrorCode.INQUIRY_002);
        }
        inquiry.answer(answer.strip(), LocalDateTime.now());
        notificationService.notify(inquiry.getUserId(), null, NotificationType.INQUIRY_ANSWERED,
                "보낸 문의에 답이 왔어요.", "/inquiry.html#inquiry-" + id);
        log.info("문의 답변: id={}", id);
        return AdminInquiryItem.of(inquiry, userRepository.findById(inquiry.getUserId()).orElseThrow());
    }
}
