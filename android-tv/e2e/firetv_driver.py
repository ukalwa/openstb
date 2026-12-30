"""Playwright-style ADB + UIAutomator driver for Android TV / Fire TV D-pad E2E tests."""

from __future__ import annotations

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Optional

BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")

KEYCODES = {
    "UP": "KEYCODE_DPAD_UP",
    "DOWN": "KEYCODE_DPAD_DOWN",
    "LEFT": "KEYCODE_DPAD_LEFT",
    "RIGHT": "KEYCODE_DPAD_RIGHT",
    "CENTER": "KEYCODE_DPAD_CENTER",
    "OK": "KEYCODE_DPAD_CENTER",
    "ENTER": "KEYCODE_ENTER",
    "BACK": "KEYCODE_BACK",
    "HOME": "KEYCODE_HOME",
}

NAV_RAIL_ORDER = [
    "Search",
    "Home",
    "Live TV",
    "Movies",
    "Series",
    "My List",
    "Settings",
]

REMOTE_DUMP_PATH = "/sdcard/openstb_e2e.xml"


@dataclass(frozen=True)
class FocusedNode:
    bounds: str
    left: int
    top: int
    right: int
    bottom: int
    texts: tuple[str, ...]

    @property
    def label(self) -> str:
        return " | ".join(self.texts)

    @property
    def in_rail(self) -> bool:
        # Expanded nav rail items span x ~ [24..440]; collapsed rail sits at x < 160.
        return self.left <= 60 and self.right <= 500 and any(
            dest in self.texts for dest in NAV_RAIL_ORDER
        )

    @property
    def rail_destination(self) -> Optional[str]:
        if not self.in_rail:
            return None
        for dest in NAV_RAIL_ORDER:
            if dest in self.texts:
                return dest
        return None


class FocusAssertionError(AssertionError):
    """Raised when a D-pad transition violates a focus expectation."""


class _TcpBridge:
    """Managed loopback TCP forwarder for LAN ADB devices.

    On macOS 15+, Homebrew `adb` and downloaded virtualenv runtimes (e.g. `uv` Python)
    can be blocked by macOS Local Network privacy (Errno 65), whereas system
    `/usr/bin/python3` is allowed to open LAN sockets. Spawning `/usr/bin/python3`
    when available lets any pytest virtualenv drive LAN Fire TV hardware reliably.
    """

    _HELPER_SCRIPT = (
        "import socket, sys, threading\n"
        "host, port = sys.argv[1], int(sys.argv[2])\n"
        "def fwd(a, b):\n"
        "    try:\n"
        "        while True:\n"
        "            d = a.recv(65536)\n"
        "            if not d:\n"
        "                break\n"
        "            b.sendall(d)\n"
        "    except OSError:\n"
        "        pass\n"
        "    finally:\n"
        "        for s in (a, b):\n"
        "            try:\n"
        "                s.close()\n"
        "            except OSError:\n"
        "                pass\n"
        "srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)\n"
        "srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)\n"
        "srv.bind(('127.0.0.1', 0))\n"
        "srv.listen(8)\n"
        "print(srv.getsockname()[1], flush=True)\n"
        "while True:\n"
        "    c, _ = srv.accept()\n"
        "    try:\n"
        "        r = socket.create_connection((host, port), timeout=5)\n"
        "        r.settimeout(None)\n"
        "        threading.Thread(target=fwd, args=(c, r), daemon=True).start()\n"
        "        threading.Thread(target=fwd, args=(r, c), daemon=True).start()\n"
        "    except OSError:\n"
        "        c.close()\n"
    )

    def __init__(self, target_host: str, target_port: int) -> None:
        self.target_host = target_host
        self.target_port = target_port
        helper_py = "/usr/bin/python3" if Path("/usr/bin/python3").exists() else sys.executable
        self._proc = subprocess.Popen(
            [helper_py, "-u", "-c", self._HELPER_SCRIPT, target_host, str(target_port)],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        )
        assert self._proc.stdout is not None
        port_line = self._proc.stdout.readline().strip()
        if not port_line.isdigit():
            err = self._proc.stderr.read() if self._proc.stderr else ""
            self.close()
            raise RuntimeError(f"Failed to start ADB TCP bridge: {port_line!r} {err!r}")
        self.local_port = int(port_line)

    def close(self) -> None:
        if self._proc.poll() is None:
            self._proc.terminate()
            try:
                self._proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self._proc.kill()


class FireTvDriver:
    """High-level D-pad test driver with Playwright-style expectations and failure artifacts."""

    def __init__(
        self,
        device: str,
        package: str = "org.openstb.tv",
        activity: str = "com.stalkerott.firetv.MainActivity",
        artifacts_dir: Path | str = Path("/tmp/openstb_e2e_artifacts"),
        use_bridge: bool = False,
    ) -> None:
        self.requested_device = device
        self.package = package
        self.activity = activity
        self.artifacts_dir = Path(artifacts_dir)
        self.artifacts_dir.mkdir(parents=True, exist_ok=True)
        self._bridge: Optional[_TcpBridge] = None
        self.serial = self._connect(device, use_bridge=use_bridge)
        self._adb = ["adb", "-s", self.serial]
        self.current_test_name = "session"
        # Prevent Fire TV's 5-minute screen sleep timer from interrupting longer E2E suites.
        try:
            self._run_adb("shell", "svc", "power", "stayon", "true", timeout=5)
            self._run_adb("shell", "input", "keyevent", "KEYCODE_WAKEUP", timeout=5)
        except Exception:  # noqa: BLE001
            pass

    def _connect(self, device: str, use_bridge: bool) -> str:
        # USB / emulator serials (no ':' host:port) do not need `adb connect` or TCP bridging.
        if ":" not in device:
            return device

        host, port_s = device.rsplit(":", 1)
        port = int(port_s)

        if not use_bridge:
            res = subprocess.run(
                ["adb", "connect", device],
                capture_output=True,
                text=True,
                timeout=10,
            )
            out = (res.stdout + res.stderr).lower()
            if "connected to" in out and self._is_online(device):
                return device

        # Fallback (or explicit --bridge): local loopback forwarder to LAN Fire TV.
        # Clear any stale loopback or target connections that may hold Fire TV's single adbd slot.
        subprocess.run(["adb", "disconnect"], capture_output=True, timeout=5)
        self._bridge = _TcpBridge(host, port)
        local_serial = f"127.0.0.1:{self._bridge.local_port}"
        res = subprocess.run(
            ["adb", "connect", local_serial],
            capture_output=True,
            text=True,
            timeout=15,
        )
        if not self._is_online(local_serial):
            raise RuntimeError(
                f"Unable to connect to Fire TV at {device} (via {local_serial}): "
                f"{res.stdout.strip()} {res.stderr.strip()}"
            )
        return local_serial

    @staticmethod
    def _is_online(serial: str) -> bool:
        out = subprocess.check_output(["adb", "devices"], text=True, timeout=10)
        for line in out.splitlines():
            parts = line.split()
            if len(parts) >= 2 and parts[0] == serial and parts[1] == "device":
                return True
        return False

    def _run_adb(self, *args: str, timeout: int = 20) -> str:
        res = subprocess.run(
            [*self._adb, *args],
            capture_output=True,
            text=True,
            timeout=timeout,
            check=True,
        )
        return res.stdout

    def cold_launch(self, wait: float = 3.2) -> None:
        self._run_adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        self._run_adb("shell", "am", "force-stop", self.package)
        self._run_adb("shell", "am", "start", "-n", f"{self.package}/{self.activity}")
        time.sleep(wait)

    def press(self, key: str, times: int = 1, wait: float = 0.55) -> None:
        keycode = KEYCODES.get(key.upper(), key)
        for _ in range(times):
            self._run_adb("shell", "input", "keyevent", keycode)
            time.sleep(wait)

    def dump_xml_raw(self, retries: int = 3) -> str:
        last_err: Optional[Exception] = None
        for attempt in range(retries):
            try:
                self._run_adb("shell", "uiautomator", "dump", REMOTE_DUMP_PATH, timeout=15)
                xml_data = self._run_adb("shell", "cat", REMOTE_DUMP_PATH, timeout=10)
                if "<hierarchy" in xml_data:
                    return xml_data
            except Exception as exc:  # noqa: BLE001
                last_err = exc
            time.sleep(0.35 * (attempt + 1))
        raise RuntimeError(f"uiautomator dump failed after {retries} retries: {last_err}")

    def dump_tree(self) -> ET.Element:
        return ET.fromstring(self.dump_xml_raw())

    def focused(self) -> Optional[FocusedNode]:
        root = self.dump_tree()
        matches: list[FocusedNode] = []
        for node in root.iter("node"):
            if node.attrib.get("focused") == "true":
                bounds = node.attrib.get("bounds", "")
                m = BOUNDS_RE.match(bounds)
                if not m:
                    continue
                left, top, right, bottom = (int(v) for v in m.groups())
                texts: list[str] = []
                for sub in node.iter("node"):
                    t = (sub.attrib.get("text") or sub.attrib.get("content-desc") or "").strip()
                    if t and t not in texts:
                        texts.append(t)
                matches.append(
                    FocusedNode(
                        bounds=bounds,
                        left=left,
                        top=top,
                        right=right,
                        bottom=bottom,
                        texts=tuple(texts),
                    )
                )
        if not matches:
            return None
        # Prefer the most specific (smallest area) focused leaf if nested nodes report focused.
        matches.sort(key=lambda n: (n.right - n.left) * (n.bottom - n.top))
        return matches[0]

    def all_texts(self) -> list[str]:
        root = self.dump_tree()
        seen: list[str] = []
        for node in root.iter("node"):
            t = (node.attrib.get("text") or "").strip()
            if t:
                seen.append(t)
        return seen

    def capture_artifacts(self, name: str) -> tuple[Path, Path]:
        safe = re.sub(r"[^A-Za-z0-9_.-]+", "_", name)
        png_path = self.artifacts_dir / f"{safe}.png"
        xml_path = self.artifacts_dir / f"{safe}.xml"
        try:
            with png_path.open("wb") as f:
                subprocess.run([*self._adb, "exec-out", "screencap", "-p"], stdout=f, timeout=15, check=True)
        except Exception:  # noqa: BLE001
            pass
        try:
            xml_path.write_text(self.dump_xml_raw(retries=1), encoding="utf-8")
        except Exception:  # noqa: BLE001
            pass
        return png_path, xml_path

    def expect_focused(
        self,
        step: str,
        *,
        contains: Optional[str] = None,
        any_of: Optional[Iterable[str]] = None,
        not_contains: Optional[str] = None,
        in_rail: Optional[bool] = None,
        in_content: Optional[bool] = None,
    ) -> FocusedNode:
        node = self.focused()
        error_reason: Optional[str] = None
        if node is None:
            error_reason = "No focused node found (focused=[]) — likely an invisible container focus trap!"
        elif contains and contains.lower() not in node.label.lower():
            error_reason = f"Expected focus label containing {contains!r}, got {node.label!r} ({node.bounds})"
        elif any_of is not None:
            candidates = list(any_of)
            if not any(c.lower() in node.label.lower() for c in candidates):
                error_reason = f"Expected focus label matching one of {candidates!r}, got {node.label!r} ({node.bounds})"
        elif not_contains and not_contains.lower() in node.label.lower():
            error_reason = f"Expected focus label NOT to contain {not_contains!r}, got {node.label!r} ({node.bounds})"
        elif in_rail is True and not node.in_rail:
            error_reason = f"Expected focus inside nav rail, got {node.label!r} ({node.bounds})"
        elif in_rail is False and node.in_rail:
            error_reason = f"Expected focus outside nav rail, got rail item {node.label!r} ({node.bounds})"
        elif in_content is True and (node.in_rail or node.left < 160):
            error_reason = f"Expected focus inside main content area (x >= 160), got {node.label!r} ({node.bounds})"

        if error_reason:
            png, xml = self.capture_artifacts(f"{self.current_test_name}_{step}_FAIL")
            raise FocusAssertionError(
                f"[{step}] {error_reason}\n"
                f"  Screenshot: {png}\n"
                f"  UI Dump:    {xml}"
            )
        assert node is not None
        return node

    def open_rail(self, max_left: int = 8, prefer_back: bool = False) -> FocusedNode:
        node = self.expect_focused("open_rail_start")
        if node.in_rail:
            return node
        if prefer_back:
            self.press("BACK", wait=0.45)
            node = self.expect_focused("open_rail_back")
            if node.in_rail:
                return node
        for step_idx in range(max_left):
            if node.in_rail:
                return node
            self.press("LEFT", wait=0.45)
            node = self.expect_focused(f"open_rail_left_{step_idx + 1}")
        return self.expect_focused("open_rail_end", in_rail=True)

    def navigate_to(self, destination: str, settle_wait: float = 1.5) -> FocusedNode:
        if destination not in NAV_RAIL_ORDER:
            raise ValueError(f"Unknown destination {destination!r}; expected one of {NAV_RAIL_ORDER}")
        node = self.open_rail(prefer_back=True)
        target_idx = NAV_RAIL_ORDER.index(destination)
        for move_idx in range(len(NAV_RAIL_ORDER) + 2):
            current_dest = node.rail_destination
            if current_dest == destination:
                break
            if current_dest is None:
                node = self.open_rail()
                continue
            current_idx = NAV_RAIL_ORDER.index(current_dest)
            direction = "DOWN" if target_idx > current_idx else "UP"
            self.press(direction, wait=0.45)
            node = self.expect_focused(f"rail_move_{destination}_{move_idx}", in_rail=True)
        self.expect_focused(f"rail_selected_{destination}", contains=destination, in_rail=True)
        self.press("CENTER", wait=settle_wait)
        return self.expect_focused(f"screen_entered_{destination}")

    def cleanup(self) -> None:
        try:
            self._run_adb("shell", "svc", "power", "stayon", "false", timeout=5)
            self._run_adb("shell", "rm", "-f", REMOTE_DUMP_PATH, timeout=5)
        except Exception:  # noqa: BLE001
            pass
        if self._bridge is not None:
            try:
                subprocess.run(["adb", "disconnect", self.serial], capture_output=True, timeout=5)
            except Exception:  # noqa: BLE001
                pass
            self._bridge.close()
            self._bridge = None
