#!/usr/bin/env bash
# 마지막 백업이 26시간 안에 성공했는지 본다. 백업이 실패해도, cron이 돌지 않아도, 서버가 꺼져도 여기서 걸린다.
# 사용: ./check-backup.sh https://도메인 [curl 옵션...]   쓰는 곳: site-monitor.yml, deploy-check.yml
set -u
url=${1:?"사이트 주소를 주세요. 예: ./check-backup.sh https://example.com"}
shift
last=$(curl -sSf -m 10 "$@" "$url/backup-status") || { echo "백업 기록을 읽지 못했다" >&2; exit 1; }
[[ $last =~ ^[0-9]+$ ]] || { echo "백업 기록이 숫자가 아니다: $last" >&2; exit 1; }
# 매일 한 번 뜨니 24시간에 cron이 늦는 몫 2시간을 더했다
age=$(( $(date +%s) - last ))
if (( age > 26 * 3600 )); then echo "마지막 백업이 $(( age / 3600 ))시간 전이다" >&2; exit 1; fi
echo "백업 정상: $(( age / 60 ))분 전"
