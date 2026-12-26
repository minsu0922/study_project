#!/usr/bin/env bash
# DB를 백업 파일 하나로 뜨고 7일치만 남긴다. 서버의 cron이 매일 부른다. 쓰는 법은 docs/35.
# 회원 정보가 든 파일이라 주인만 읽게 만든다.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
mkdir -p backups status

# 같은 초에 두 번 뜨면(되돌리기 직전의 백업) 이름이 겹쳐 되돌릴 파일을 덮어쓴다
base="backups/csquiz-$(date +%Y%m%d-%H%M%S)"
file="$base.sql.gz"
n=1
while [ -e "$file" ]; do n=$((n + 1)); file="$base-$n.sql.gz"; done
docker compose exec -T mysql sh -c \
    'MYSQL_PWD=$MYSQL_PASSWORD exec mysqldump -ucsquiz --single-transaction --no-tablespaces --default-character-set=utf8mb4 csquiz' \
    | gzip > "$file.tmp"
# 덤프가 중간에 끊겨도 gzip은 성공한다. 끝 줄이 있어야 다 뜬 것이다
gunzip -c "$file.tmp" | tail -n 1 | grep -q 'Dump completed' || { rm -f "$file.tmp"; echo "백업이 끝까지 안 됐다" >&2; exit 1; }
mv "$file.tmp" "$file"

find backups -name 'csquiz-*.sql.gz' -mtime +6 -delete
# 성공한 시각을 Caddy가 /backup-status로 내보낸다. 감시가 읽어 오래됐으면 메일을 보낸다(check-backup.sh)
date +%s > status/last-backup.tmp && mv status/last-backup.tmp status/last-backup
echo "$file"
