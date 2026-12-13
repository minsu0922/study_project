package project.study.study_project.user.support;

import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.user.domain.Role;
import project.study.study_project.user.domain.User;
import project.study.study_project.user.repository.UserRepository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 닉네임 규칙 — 가입 전 확인, 가입, 닉네임 변경이 같은 것을 본다. 화면의 같은 규칙은 js/field-check.js에 있다.
 *
 * <p>누구나 "관리자"로 가입할 수 있으면 토론에서 운영진 행세를 할 수 있다. 글자가 들어 있기만
 * 해도 막는다("관리자1", "admin_kr") — 정확히 같은 말만 막으면 숫자 하나로 피해 간다.
 * 그 대가로 "badminton"처럼 우연히 들어 있는 이름도 막힌다. 사칭을 놓치는 쪽보다 낫다.
 */
public final class NicknameRule {

    public static final String PATTERN = "^[가-힣A-Za-z0-9_]{2,12}$";
    public static final String MESSAGE = "닉네임은 2~12자의 한글·영문·숫자·밑줄만 쓸 수 있어요.";

    private static final List<String> RESERVED =
            List.of("관리자", "운영자", "운영진", "어드민", "admin", "csquiz");

    private NicknameRule() {
    }

    /**
     * 이 닉네임을 쓸 수 없는 이유. 쓸 수 있으면 비어 있다.
     *
     * @param owner 닉네임을 바꾸는 회원. 가입이면 {@code null}. 운영진으로 보이는 말은 관리자만 쓰고,
     *              자기가 쓰던 이름은 중복으로 보지 않는다
     */
    public static Optional<ErrorCode> findProblem(String nickname, User owner, UserRepository users) {
        if ((owner == null || owner.getRole() != Role.ADMIN) && isReserved(nickname)) {
            return Optional.of(ErrorCode.DISCUSSION_010);
        }
        boolean taken = owner == null ? users.existsByNickname(nickname)
                : users.existsByNicknameAndIdNot(nickname, owner.getId());
        return taken ? Optional.of(ErrorCode.DISCUSSION_004) : Optional.empty();
    }

    private static boolean isReserved(String nickname) {
        String lowered = nickname.toLowerCase(Locale.ROOT);
        return RESERVED.stream().anyMatch(lowered::contains);
    }
}
