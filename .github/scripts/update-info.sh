#!/usr/bin/env bash
# Tạo update.properties để app tự biết có bản mới (đọc bởi update/UpdateInfo.kt).
# Cách dùng: update-info.sh <apk> <output-metadata.json của Gradle> <whatsnew.txt> <tệp ra>
# App chỉ mời cập nhật khi versionCode trong android/app/build.gradle.kts tăng.
set -euo pipefail
apk=$1 meta=$2 notes=$3 out=$4
{
  echo "versionCode=$(jq -er '.elements[0].versionCode' "$meta")"
  echo "versionName=$(jq -er '.elements[0].versionName' "$meta")"
  echo "sha256=$(sha256sum "$apk" | cut -d' ' -f1)"
  echo "size=$(stat -c %s "$apk")"
  grep -v '^[[:space:]]*$' "$notes" | awk '{print "note." NR "=" $0}'
} > "$out"
cat "$out"
