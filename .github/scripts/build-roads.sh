#!/usr/bin/env bash
# Dựng roads.bin (đường, giới hạn tốc độ, camera Hà Nội) từ OpenStreetMap.
# Cách dùng: build-roads.sh <tệp ra>. Cần osmium-tool và gnavtools; giữ tệp tải về trong ./osm.
set -euo pipefail
out=$1
HANOI_BBOX=${HANOI_BBOX:-105.28,20.56,106.03,21.39}
INNER_BBOX=${INNER_BBOX:-105.74,20.95,105.92,21.10}
mkdir -p osm/cameras "$(dirname "$out")"
if [ ! -f osm/vietnam-latest.osm.pbf ]; then
  curl -fsSL --retry 4 --retry-delay 10 -o osm/vietnam.part https://download.geofabrik.de/asia/vietnam-latest.osm.pbf
  mv osm/vietnam.part osm/vietnam-latest.osm.pbf
fi
osmium extract -b "$HANOI_BBOX" -s smart osm/vietnam-latest.osm.pbf -o osm/hanoi.osm.pbf --overwrite
ts=$(osmium fileinfo -e -g header.option.osmosis_replication_timestamp osm/vietnam-latest.osm.pbf || echo "?")
python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm osm/hanoi.osm.pbf --out osm/cameras/located.csv
python -m gnavtools.roadsdb osm/hanoi.osm.pbf --urban "$INNER_BBOX" --cameras osm/cameras/located.csv \
  --note "Bản trích Geofabrik, mốc $ts. Camera: Công an TP Hà Nội công bố 2026-04-01, vị trí suy từ OSM." --out "$out"
ls -l "$out"
