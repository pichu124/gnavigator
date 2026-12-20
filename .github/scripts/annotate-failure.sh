#!/usr/bin/env bash
# Đưa 40 dòng cuối của log thành một annotation lỗi, để đọc được qua API check-runs
# mà không cần tải log (phiên Claude Code trên cloud không tải được log của Actions).
log="$1"; title="${2:-build failed}"
[ -f "$log" ] || exit 0
msg=$(tail -n 40 "$log" | sed -e 's/%/%25/g' -e 's/\r//g' | awk '{printf "%s%%0A", $0}')
echo "::error title=${title}::${msg}"
