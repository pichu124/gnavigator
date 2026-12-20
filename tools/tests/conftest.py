from pathlib import Path

import pytest

from gnavtools import osmload

FIXTURE = Path(__file__).parent / "fixtures" / "mini_hanoi.osm"


@pytest.fixture(scope="session")
def mini() -> osmload.OsmData:
    return osmload.load(FIXTURE)
