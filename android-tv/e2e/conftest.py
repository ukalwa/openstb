"""Pytest configuration and shared Fire TV fixture for OpenSTB D-pad E2E tests."""

from __future__ import annotations

import os
from pathlib import Path
from typing import Generator

import pytest

from firetv_driver import FireTvDriver


def pytest_addoption(parser: pytest.Parser) -> None:
    parser.addoption(
        "--device",
        action="store",
        default=os.environ.get("FIRETV_DEVICE", "192.168.0.81:5555"),
        help="ADB device serial or host:port (env: FIRETV_DEVICE, default: 192.168.0.81:5555)",
    )
    parser.addoption(
        "--package",
        action="store",
        default=os.environ.get("OPENSTB_PACKAGE", "org.openstb.tv"),
        help="Android applicationId under test (default: org.openstb.tv)",
    )
    parser.addoption(
        "--artifacts-dir",
        action="store",
        default=os.environ.get("OPENSTB_E2E_ARTIFACTS", "/tmp/openstb_e2e_artifacts"),
        help="Directory to store failure screenshots and UI hierarchy XML dumps",
    )
    parser.addoption(
        "--bridge",
        action="store_true",
        default=False,
        help="Force TCP loopback bridge for LAN ADB connections",
    )


@pytest.fixture(scope="session")
def tv(request: pytest.FixtureRequest) -> Generator[FireTvDriver, None, None]:
    driver = FireTvDriver(
        device=request.config.getoption("--device"),
        package=request.config.getoption("--package"),
        artifacts_dir=Path(request.config.getoption("--artifacts-dir")),
        use_bridge=bool(request.config.getoption("--bridge")),
    )
    driver.cold_launch()
    try:
        yield driver
    finally:
        driver.cleanup()


@pytest.fixture(autouse=True)
def _track_test_name(request: pytest.FixtureRequest, tv: FireTvDriver) -> Generator[None, None, None]:
    tv.current_test_name = request.node.name
    yield
