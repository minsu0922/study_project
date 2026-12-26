#!/usr/bin/env bash
# 사이트가 살아 있는지 본다. 1분 안에 세 번 다 실패해야 실패로 끝난다. 잠깐 끊긴 것으로 메일을 보내지 않기 위해서다.
# 사용: ./check-site.sh https://도메인 [curl 옵션...]   쓰는 곳: site-monitor.yml, deploy-check.yml
set -u
url=${1:?"사이트 주소를 주세요. 예: ./check-site.sh https://example.com"}
shift
for i in 1 2 3; do
    body=$(curl -sS -m 10 "$@" "$url/actuator/health/essential" 2>&1)
    if [[ $body == *'"UP"'* ]]; then
        echo "살아 있음: $url"
        exit 0
    fi
    echo "$i번째 실패: ${body:-응답 없음}" >&2
    [ "$i" -lt 3 ] && sleep 20
done
exit 1
