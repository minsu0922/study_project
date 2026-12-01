/* 열차 칸 — 열 문제 이하의 진행을 칸으로 보인다(홈의 오늘의 열차, 풀이 화면).
 * 맞고 틀림은 나타내지 않는다. 점수를 보여 주면 남은 문제를 푸는 태도가 바뀐다(player.js render 주석). */

const TRAIN_MAX = 10;

/**
 * @param total 전체 칸 수
 * @param done  지나온 칸 수
 * @param now   지금 칸(0부터). 없으면 -1
 */
function trainHtml(total, done, now = -1, label = "진행") {
  const cars = Array.from({ length: total }, (_, i) =>
    `<i class="${i < done ? "on" : ""}${i === now ? " now" : ""}"></i>`).join("");
  return `<div class="train" role="progressbar" aria-label="${escapeHtml(label)}" aria-valuemin="0" aria-valuemax="${total}" aria-valuenow="${done}">${cars}</div>`;
}
