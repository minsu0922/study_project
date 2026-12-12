package project.study.study_project.user.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.user.domain.SocialAccount;
import project.study.study_project.user.domain.SocialProvider;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.dto.LoginMethodsResponse;
import project.study.study_project.user.repository.SocialAccountRepository;
import project.study.study_project.user.repository.UserRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 회원에게 연결된 소셜 계정을 찾고, 잇고, 끊는다(docs/34). 구글에 다녀오는 일은 auth 패키지가 한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialAccountService {

    private final SocialAccountRepository socialAccountRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Optional<Long> findUserId(SocialProvider provider, String providerUserId) {
        return socialAccountRepository.findByProviderAndProviderUserId(provider, providerUserId)
                .map(SocialAccount::getUserId);
    }

    @Transactional(readOnly = true)
    public LoginMethodsResponse methods(Long userId, boolean confirmed) {
        User user = userRepository.getAuthenticated(userId);
        List<SocialProvider> linked = socialAccountRepository.findByUserIdOrderById(userId).stream()
                .map(SocialAccount::getProvider).toList();
        return new LoginMethodsResponse(user.getUsername(), user.hasPassword(), linked, confirmed);
    }

    /**
     * 소셜 계정을 회원에게 잇는다. 이미 이어 둔 같은 계정이면 그대로 성공이다.
     *
     * @throws BusinessException 다른 회원의 계정이거나, 이 회원이 같은 제공자의 다른 계정을 쓰고 있으면 SOCIAL_002
     */
    @Transactional
    public void link(Long userId, SocialProvider provider, String providerUserId) {
        Optional<Long> owner = findUserId(provider, providerUserId);
        if (owner.isPresent()) {
            if (owner.get().equals(userId)) {
                return;
            }
            throw new BusinessException(ErrorCode.SOCIAL_002);
        }
        try {
            socialAccountRepository.saveAndFlush(
                    SocialAccount.of(userId, provider, providerUserId, LocalDateTime.now()));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.SOCIAL_002);
        }
        log.info("소셜 계정 연결: userId={} provider={}", userId, provider);
    }

    /** 연결을 끊는다. 이것 말고 로그인할 방법이 없으면 SOCIAL_003으로 거절한다. 연결이 없으면 조용히 성공이다. */
    @Transactional
    public void unlink(Long userId, SocialProvider provider) {
        User user = userRepository.getAuthenticated(userId);
        List<SocialAccount> accounts = socialAccountRepository.findLockedByUserId(userId);
        accounts.stream().filter(a -> a.getProvider() == provider).findFirst().ifPresent(account -> {
            if (!user.hasPassword() && accounts.size() == 1) {
                throw new BusinessException(ErrorCode.SOCIAL_003);
            }
            socialAccountRepository.delete(account);
            eventPublisher.publishEvent(new SocialDisconnected(provider, account.getProviderUserId()));
            log.info("소셜 계정 연결 끊기: userId={} provider={}", userId, provider);
        });
    }
}
