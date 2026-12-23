#!/usr/bin/env bash
# Dựng roads.bin (đường và giới hạn tốc độ miền Bắc, camera Hà Nội) từ OpenStreetMap.
# Trong DETAIL_BBOX giữ mọi đường; ngoài đó chỉ giữ đường chính và đường có tên.
# Cách dùng: build-roads.sh <tệp ra>. Cần osmium-tool và gnavtools; giữ tệp tải về trong ./osm.
set -euo pipefail
out=$1
HANOI_BBOX=${HANOI_BBOX:-105.28,20.56,106.03,21.39}
NORTH_BBOX=${NORTH_BBOX:-102.0,19.85,108.3,23.5}
DETAIL_BBOX=${DETAIL_BBOX:-105.15,20.52,106.10,21.44}
INNER_BBOX=${INNER_BBOX:-105.74,20.95,105.92,21.10}
mkdir -p osm/cameras "$(dirname "$out")"
if [ ! -f osm/vietnam-latest.osm.pbf ]; then
  curl -fsSL --retry 4 --retry-delay 10 -o osm/vietnam.part https://download.geofabrik.de/asia/vietnam-latest.osm.pbf
  mv osm/vietnam.part osm/vietnam-latest.osm.pbf
fi
osmium extract -b "$NORTH_BBOX" -s smart osm/vietnam-latest.osm.pbf -o osm/north.osm.pbf --overwrite
# Camera chỉ có của Hà Nội: định vị trong vùng nhỏ để không nhầm với phố trùng tên ở tỉnh khác.
osmium extract -b "$HANOI_BBOX" -s smart osm/north.osm.pbf -o osm/hanoi.osm.pbf --overwrite
ts=$(osmium fileinfo -e -g header.option.osmosis_replication_timestamp osm/vietnam-latest.osm.pbf || echo "?")
python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm osm/hanoi.osm.pbf --out osm/cameras/located.csv
python -m gnavtools.roadsdb osm/north.osm.pbf --urban "$INNER_BBOX" --detail "$DETAIL_BBOX" --towns data/towns.csv --cameras osm/cameras/located.csv \
  --note "Bản trích Geofabrik, mốc $ts. Camera: Công an TP Hà Nội công bố 2026-04-01, vị trí suy từ OSM." --out "$out"
ls -l "$out"
