#!/usr/bin/env bash
# Dựng roads.bin (đường, giới hạn tốc độ, camera và chỗ hay phạt tốc độ ở miền Bắc) từ OpenStreetMap và thư mục data.
# Trong DETAIL_BBOX giữ mọi đường; ngoài đó chỉ giữ đường chính và đường có tên.
# Cách dùng: build-roads.sh <tệp ra>. Cần osmium-tool và gnavtools; giữ tệp tải về trong ./osm.
set -euo pipefail
out=$1
HANOI_BBOX=${HANOI_BBOX:-105.28,20.56,106.03,21.39}
HAIPHONG_BBOX=${HAIPHONG_BBOX:-106.40,20.60,106.85,21.02}
NORTH_BBOX=${NORTH_BBOX:-102.0,19.85,108.3,23.5}
DETAIL_BBOX=${DETAIL_BBOX:-105.15,20.52,106.10,21.44}
INNER_BBOX=${INNER_BBOX:-105.74,20.95,105.92,21.10}
mkdir -p osm/cameras "$(dirname "$out")"
if [ ! -f osm/vietnam-latest.osm.pbf ]; then
  curl -fsSL --retry 4 --retry-delay 10 -o osm/vietnam.part https://download.geofabrik.de/asia/vietnam-latest.osm.pbf
  mv osm/vietnam.part osm/vietnam-latest.osm.pbf
fi
osmium extract -b "$NORTH_BBOX" -s smart osm/vietnam-latest.osm.pbf -o osm/north.osm.pbf --overwrite
# Camera mỗi thành phố được định vị trong khung của thành phố đó để không nhầm với phố trùng tên ở nơi khác.
osmium extract -b "$HANOI_BBOX" -s smart osm/north.osm.pbf -o osm/hanoi.osm.pbf --overwrite
osmium extract -b "$HAIPHONG_BBOX" -s smart osm/north.osm.pbf -o osm/haiphong.osm.pbf --overwrite
ts=$(osmium fileinfo -e -g header.option.osmosis_replication_timestamp osm/vietnam-latest.osm.pbf || echo "?")
cams=()
locate() { # <tệp osm> <tệp csv>
  local located="osm/cameras/$1-$(basename "$2")"
  python -m gnavtools.cameras "$2" --osm "osm/$1.osm.pbf" --out "$located"
  cams+=(--cameras "$located")
}
for f in data/cameras/*.csv; do locate hanoi "$f"; done
for f in data/cameras/hai-phong/*.csv; do locate haiphong "$f"; done
# Các danh sách đã có sẵn toạ độ: camera của vn-road-data chỉ bù chỗ còn thiếu.
for f in data/cameras/vn-road-data/*.csv; do cams+=(--more-cameras "$f"); done
for f in data/enforcement/*.csv; do cams+=(--spots "$f"); done
python -m gnavtools.roadsdb osm/north.osm.pbf --urban "$INNER_BBOX" --detail "$DETAIL_BBOX" --towns data/towns.csv --limits data/limits.csv "${cams[@]}" \
  --note "Bản trích Geofabrik, mốc $ts. Camera: Công an TP Hà Nội (1/4/2026, gồm danh sách dự kiến) và Hải Phòng (từ 31/3/2025), vị trí suy từ OSM; các tỉnh khác theo công an tỉnh, toạ độ của vn-road-data (ODbL); thêm camera người dùng OSM ghi, chưa kiểm chứng. Chỗ hay phạt tốc độ: thông báo của công an tỉnh, vị trí gần đúng." --out "$out"
ls -l "$out"
