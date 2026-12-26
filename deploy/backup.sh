#!/usr/bin/env bash
# DB를 백업 파일 하나로 뜨고 7일치만 남긴다. 서버의 cron이 매일 부른다. 쓰는 법은 docs/35.
# 회원 정보가 든 파일이라 주인만 읽게 만든다.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
mkdir -p backups

file="backups/csquiz-$(date +%Y%m%d-%H%M%S).sql.gz"
docker compose exec -T mysql sh -c \
    'MYSQL_PWD=$MYSQL_PASSWORD exec mysqldump -ucsquiz --single-transaction --no-tablespaces --default-character-set=utf8mb4 csquiz' \
    | gzip > "$file.tmp"
# 덤프가 중간에 끊겨도 gzip은 성공한다. 끝 줄이 있어야 다 뜬 것이다
gunzip -c "$file.tmp" | tail -n 1 | grep -q 'Dump completed' || { rm -f "$file.tmp"; echo "백업이 끝까지 안 됐다" >&2; exit 1; }
mv "$file.tmp" "$file"

find backups -name 'csquiz-*.sql.gz' -mtime +6 -delete
echo "$file"
