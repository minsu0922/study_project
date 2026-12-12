package project.study.study_project.user.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import project.study.study_project.user.domain.SocialAccount;
import project.study.study_project.user.domain.SocialProvider;

import java.util.List;
import java.util.Optional;

public interface SocialAccountRepository extends JpaRepository<SocialAccount, Long> {

    Optional<SocialAccount> findByProviderAndProviderUserId(SocialProvider provider, String providerUserId);

    List<SocialAccount> findByUserIdOrderById(Long userId);

    /** 연결을 끊을 때 쓴다. 두 제공자를 동시에 끊어 로그인 방법이 하나도 안 남는 일을 막으려고 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<SocialAccount> findLockedByUserId(Long userId);
}
