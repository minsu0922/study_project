#!/usr/bin/env bash
# 앱을 그 커밋의 이미지로 바꾼다. 새 앱이 뜨지 않으면 바로 전 이미지로 돌아간다. 쓰는 법은 docs/35.
# 되돌릴 때도 이 스크립트에 전 커밋을 준다. 배포한 기록은 deploys.log에 남는다.
set -euo pipefail
cd "$(dirname "$0")"
new=${1:?"배포할 커밋의 전체 SHA(40자)를 주세요. CI가 이미지에 붙인 이름이다"}
# .env에 그대로 써 넣는 값이라 모양을 먼저 본다
[[ $new =~ ^[0-9a-f]{40}$ ]] || { echo "SHA가 아니다: $new" >&2; exit 1; }

image=ghcr.io/minsu0922/study_project
old=$(sed -n 's/^APP_TAG=//p' .env | tail -n 1)
old=${old:-latest}

set_tag() {
    if grep -q '^APP_TAG=' .env; then sed -i "s/^APP_TAG=.*/APP_TAG=$1/" .env; else echo "APP_TAG=$1" >> .env; fi
}
log() { echo "$(date '+%F %T') $*" >> deploys.log; }

# 받다가 실패하면 지금 앱은 그대로다
docker image inspect "$image:$new" > /dev/null 2>&1 || docker pull -q "$image:$new"
# 새 버전이 표를 바꾼 뒤 되돌려야 하면 이 파일로 DB를 되돌린다
before=$(./backup.sh)

set_tag "$new"
if docker compose up -d --wait --wait-timeout 180 app; then
    log "$old -> $new"
    echo "배포 끝: $new (배포 전 백업: $before)"
    exit 0
fi

echo "새 앱이 뜨지 않아 $old 로 돌아간다" >&2
docker compose logs --tail 40 app >&2 || true
set_tag "$old"
if ! docker compose up -d --wait --wait-timeout 180 app; then
    log "$new 실패, $old 도 뜨지 않음"
    echo "전 이미지도 뜨지 않는다. 새 버전이 표를 바꿨을 수 있다:" >&2
    echo "  ./restore.sh $before 뒤에 ./deploy.sh $old" >&2
    exit 2
fi
log "$new 실패, $old 로 돌아감"
exit 1
