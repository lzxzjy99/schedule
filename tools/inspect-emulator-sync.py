"""Read only fixed browser diagnostics; does not restart the app or inspect page/form data."""
from pathlib import Path
import json, subprocess, re
root = Path(__file__).resolve().parents[1]
base = [str(root / "android-sdk/platform-tools/adb.exe"), "-s", "emulator-5562"]
def run(*args):
    return subprocess.run([*base, *args], capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=20).stdout
pids = run("shell", "pidof", "com.lzx21.schedule").strip().split()
result = {"appRunning": bool(pids)}
if pids:
    trace = run("logcat", "-d", "-v", "brief", "--pid=" + pids[0], "QingkeBrowser:I", "*:S")
    events = [line for line in trace.splitlines() if "QingkeBrowser" in line]
    result.update({"bridgeConnections": trace.count("PORT_CONNECTED"), "readRequests": trace.count("REQUEST_read"),
                   "semesterRequests": trace.count("REQUEST_semester"), "portalRequests": trace.count("REQUEST_portal"),
                   "recentEvents": events[-20:]})
folder = root / ".local-research/emulator"
folder.mkdir(parents=True, exist_ok=True)
(folder / "sync-inspection.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
print(json.dumps(result, indent=2))
