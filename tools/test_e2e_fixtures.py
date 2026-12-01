"""Tests of the Playwright fixtures that copy demo data (P-38 spec Section 6.10)."""

from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def test_service_map_fixture_equals_the_data_file():
    """The fixture tests/e2e/fixtures/02-service-map.yaml is a byte-for-byte copy of DD-F-02."""
    fixture = ROOT / "tests" / "e2e" / "fixtures" / "02-service-map.yaml"
    data = ROOT / "docs" / "31-demo-data" / "02-service-map.yaml"
    assert fixture.read_bytes() == data.read_bytes()
