"""Run the real Android startup path on the project emulator; never reads login fields."""
from pathlib import Path
import argparse, json, re, subprocess, time, xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
adb = root / "android-sdk/platform-tools/adb.exe"
serial = "emulator-5562"
package = "com.lzx21.schedule"
report = root / ".local-research/emulator"
report.mkdir(parents=True, exist_ok=True)
parser = argparse.ArgumentParser()
parser.add_argument("--screenshot", action="store_true")
parser.add_argument("--require-bridge", action="store_true", help="Require a real Gecko extension port connection")
parser.add_argument("--sync", action="store_true", help="Tap the real home sync button before monitoring")
args = parser.parse_args()
def run(*arguments, timeout=20):
    return subprocess.run([str(adb), "-s", serial, *arguments], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout)
def app_pid():
    value = run("shell", "pidof", package).stdout.strip().split()
    return value[0] if value else None
run("shell", "am", "force-stop", package)
launch = run("shell", "am", "start", "-W", "-n", package + "/.MainActivity", timeout=30)
initial = app_pid()
if not initial:
    result = {"passed": False, "reason": "No application process after launch"}
else:
    if args.sync:
        run("shell", "uiautomator", "dump", "/data/local/tmp/qingke-ui.xml")
        hierarchy = ET.fromstring(run("exec-out", "cat", "/data/local/tmp/qingke-ui.xml").stdout)
        button = next((node for node in hierarchy.iter("node")
                       if node.get("content-desc") == "同步课表" or node.get("text") == "同步"), None)
        if button is None:
            raise RuntimeError("The sync button is not visible; explicit render verification did not run")
        left, top, right, bottom = map(int, re.findall(r"\d+", button.get("bounds", "")))
        touch = run("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
        if touch.returncode:
            raise RuntimeError("Could not trigger the emulator sync button")
    stable = True
    for _ in range(10):
        time.sleep(2)
        if app_pid() != initial:
            stable = False
            break
    crash = run("logcat", "-b", "crash", "-d", "-v", "brief", "--pid=" + initial).stdout
    # Persist crash information for this process only; never include URLs or page contents.
    cleaned = re.sub(r"https?://\S+", "[URL redacted]", crash)
    (report / "startup-current-crash.log").write_text(cleaned, encoding="utf-8")
    trace = run("logcat", "-d", "-v", "brief", "--pid=" + initial, "QingkeBrowser:I", "*:S").stdout
    (report / "browser-connection.log").write_text(trace, encoding="utf-8")
    bridge = "PORT_CONNECTED" in trace
    result = {"passed": stable and "FATAL EXCEPTION" not in crash and (not args.require_bridge or bridge),
              "sameProcessFor20Seconds": stable, "fatalException": "FATAL EXCEPTION" in crash,
              "syncTriggered": args.sync, "bridgeConnected": bridge, "pid": int(initial)}
if args.screenshot:
    with (report / "startup-current.png").open("wb") as output:
        subprocess.run([str(adb), "-s", serial, "exec-out", "screencap", "-p"], stdout=output, check=True, timeout=15)
(report / "startup-smoke.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
print(json.dumps(result))
raise SystemExit(0 if result["passed"] else 1)
