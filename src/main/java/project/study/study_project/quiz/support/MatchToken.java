package project.study.study_project.quiz.support;

import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 짝짓기 오른쪽 항목의 식별자 — 행 id 대신 쓰는 <b>되돌릴 수 없는 짧은 토큰</b>(2026-08-31).
 *
 * <p><b>왜 행 id를 그대로 못 쓰는가.</b> 짝짓기는 한 {@code choice} 행이 한 쌍이다
 * (왼쪽 {@code text} ↔ 오른쪽 {@code match_text}, V16). 그래서 오른쪽 항목을 그 행의 id와 함께
 * 내보내면, 왼쪽 항목의 id와 같은 값을 찾는 것만으로 답이 드러난다 — 오른쪽 열을 아무리 섞어도
 * 소용없다. 이 저장소가 {@code Choice.isCorrect}를 응답에서 빼는 것과 <b>정확히 같은 사고</b>이고,
 * 응답을 한 번 열어 보면 끝나므로 훨씬 눈에 띈다.
 *
 * <p><b>왜 서버가 섞는 순서를 기억하지 않는가.</b> "이번 응답에서 3번은 어느 행이었다"를 들고
 * 있으면 세션 상태가 생긴다. 채점 API는 지금 무상태라 어느 인스턴스로 가도 같은 결과가 나오는데,
 * 그 성질을 짝짓기 하나 때문에 버릴 이유가 없다. 토큰이 <b>텍스트만으로 다시 계산되면</b>
 * 기억할 것이 없어진다.
 *
 * <p><b>비밀키를 섞지 않는 이유.</b> 이 토큰은 위조를 막는 물건이 아니다. 학습자는 오른쪽
 * 텍스트를 이미 화면에서 다 보고 있고, 토큰은 그 텍스트에서 계산되므로 스스로 만들어 볼 수도
 * 있다. 그래도 <b>아무것도 알아내지 못한다</b> — 토큰이 말해 주는 것은 "이 토큰은 저 텍스트의
 * 것"뿐이고, 그건 응답에 이미 나란히 실려 있다. 감춰야 하는 것은 <b>어느 왼쪽 항목과 짝인가</b>
 * 하나이고, 그 정보는 행에만 있어 토큰에 들어가지 않는다. 목적에 없는 안전장치를 붙이면
 * 키 관리라는 새 숙제만 생긴다.
 *
 * <p><b>왜 12자리인가.</b> 한 문제의 오른쪽 항목은 넷이다. 6바이트(48비트)면 넷 사이의 충돌은
 * 사실상 없고, 설령 부딪혀도 그건 두 오른쪽 텍스트가 <b>완전히 같다</b>는 뜻이라 어느 쪽에
 * 연결하든 정답이다(그런 문제는 애초에 {@code ProblemItemRule}이 중복으로 걸러 낸다).
 * 더 길게 잡으면 사용자 답 문자열만 길어진다 — {@code submission.user_answer}가 500자다.
 */
public final class MatchToken {

    /** 토큰 길이(16진수 문자 수) — 6바이트 = 12자. */
    private static final int LENGTH = 12;

    private MatchToken() {
        // 인스턴스화 방지 — 순수 함수 하나만 담는 유틸리티
    }

    /**
     * 오른쪽 항목의 토큰을 계산한다.
     *
     * <p>{@code problemId}를 함께 넣는 이유: 같은 설명 문장이 다른 문제에도 쓰일 수 있는데,
     * 그때 토큰까지 같으면 <b>다른 문제의 답을 이 문제에 제출</b>했을 때 우연히 통과할 여지가
     * 생긴다. 채점은 어차피 이 문제의 행만 보므로 실제로 뚫리지는 않지만, 같은 값이 다른 뜻으로
     * 돌아다니는 상태는 나중에 로그를 읽을 때 사람을 헷갈리게 한다.
     *
     * <p>앞뒤 공백을 정규화하는 이유: 검수자가 오른쪽 문장 끝에 공백 하나를 더 넣고 저장하면
     * 토큰이 통째로 바뀐다. 화면에는 아무 차이가 없는데 채점만 어긋나는 종류의 사고라,
     * 계산 전에 한 번 다듬는다.
     *
     * @param matchText 오른쪽 항목 원문. {@code null}이거나 공백이면 {@code null}
     *                  (짝짓기가 아닌 보기 행이 여기로 들어오는 경우)
     */
    public static String of(Long problemId, String matchText) {
        if (matchText == null || matchText.isBlank()) {
            return null;
        }
        String seed = problemId + " " + matchText.trim();
        return HexFormat.of()
                .formatHex(sha256(seed.getBytes(StandardCharsets.UTF_8)))
                .substring(0, LENGTH);
    }

    /**
     * SHA-256 — {@link NoSuchAlgorithmException}을 여기서 삼킨다.
     *
     * <p>SHA-256은 모든 JVM이 반드시 제공해야 하는 알고리즘이라 이 예외는 실제로는 일어나지
     * 않는다. 그래도 검사 예외라 어딘가에서는 잡아야 하는데, 부르는 쪽마다 {@code try}를
     * 쓰게 하면 정작 읽어야 할 채점 로직이 예외 처리에 묻힌다. 일어나면 그건 환경이 망가진
     * 것이므로 500(COMMON_500)으로 올려 보낸다.
     */
    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new BusinessException(ErrorCode.COMMON_500, "SHA-256을 쓸 수 없는 환경이에요.");
        }
    }
}
