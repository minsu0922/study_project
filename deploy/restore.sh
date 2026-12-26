#!/usr/bin/env bash
# 백업 파일 하나로 DB를 되돌린다. 쓰는 법은 docs/35.
# 그 뒤에 생긴 가입·풀이 기록은 사라지므로, 먼저 지금 상태를 한 벌 떠 둔다.
set -euo pipefail
cd "$(dirname "$0")"
file=${1:?"백업 파일을 주세요. 예: ./restore.sh backups/csquiz-20270101-030000.sql.gz"}
gzip -t "$file"

./backup.sh || echo "지금 상태를 백업하지 못했다. 그대로 되돌린다" >&2
trap 'echo "되돌리기 실패: 앱을 멈춘 채로 둔다. 다른 백업 파일로 다시 실행한다" >&2' ERR

docker compose stop app
gunzip -c "$file" | docker compose exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_PASSWORD exec mysql -ucsquiz csquiz'
# 문서 캐시가 옛 내용을 보여 주지 않게 비운다. 로그인 유지 정보도 함께 지워져 모두 다시 로그인한다
docker compose exec -T redis redis-cli FLUSHALL > /dev/null
docker compose up -d --wait app
echo "되돌림: $file"
