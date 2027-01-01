import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess as sp
import time
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description="Build, test and smoke-test Gym Trainer. Clears its preview data on a disposable emulator.")
parser.add_argument("serial", help="API 36 emulator serial, e.g. emulator-5554")
parser.add_argument("screenshots", type=Path)
parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
parser.add_argument("--upgrade-from", type=Path, help="Optional older debug APK with the same preview package and signer")
parser.add_argument("--back-key", action="store_true", help="Cover system back via key event when the emulator cannot dispatch edge swipes")
args = parser.parse_args()
sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
adb_path = str(Path(sdk) / "platform-tools/adb") if sdk else shutil.which("adb")
if not adb_path or not re.fullmatch(r"emulator-\d+", args.serial):
    parser.error("An Android SDK and an explicit disposable emulator serial are required")
adb = [adb_path, "-s", args.serial]
folder = args.screenshots
folder.mkdir(parents=True, exist_ok=True)
app = "com.shubhpandiya.gymtrainer.preview"
temp = "/data/local/tmp/gym-window.xml"

def call(*args):
    return sp.check_output(adb + list(args))

def shell(*args):
    return call("shell", *map(str, args))

def nodes():
    for _ in range(3):
        if b"dumped to" in shell("uiautomator", "dump", temp):
            return list(ET.fromstring(call("exec-out", "cat", temp)).iter("node"))
    raise RuntimeError("Android UI hierarchy unavailable")

def labels(ns):
    return [n.get("text") for n in ns if n.get("text")]

def bounds(n):
    return tuple(map(int, re.findall(r"\d+", n.get("bounds"))))

def click(n):
    a, b, c, d = bounds(n)
    shell("input", "tap", (a + c) // 2, (b + d) // 2)
    time.sleep(0.3)

def tap(text, scroll=False, substring=False):
    for _ in range(8 if scroll else 1):
        ns = nodes()
        for n in ns:
            actual = n.get("text", "").casefold()
            if (text.casefold() in actual) if substring else (text.casefold() == actual):
                click(n)
                return
        if scroll:
            pane = next(n for n in ns if n.get("class") == "android.widget.ScrollView")
            a, b, c, d = bounds(pane)
            x = (a + c) // 2
            shell("input", "swipe", x, b + (d - b) * 4 // 5, b + (d - b) // 4, 380)
    raise AssertionError((text, labels(ns)))

def expect(*texts):
    on_screen = "\n".join(labels(nodes()))
    for text in texts:
        assert text.casefold() in on_screen.casefold(), (text, on_screen)

def tab(title):
    ns = nodes()
    for n in ns:
        if n.get("content-desc") == title and n.get("clickable") == "true":
            click(n)
            return
    raise AssertionError((title, labels(ns)))

def field(index, value, clear=False):
    ns = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
    click(ns[index])
    if clear:
        shell("input", "keyevent", "KEYCODE_MOVE_END", *["KEYCODE_DEL"] * 8)
    if value:
        shell("input", "text", value.replace(" ", "%s"))

def launch():
    shell("am", "start", "-W", "-n", app + "/com.shubhpandiya.gymtrainer.MainActivity")

def installed_version():
    match = re.search(rb"^\s*versionCode=(\d+)\b", shell("dumpsys", "package", app), re.MULTILINE)
    assert match, f"Unable to read the version code for {app}"
    return int(match[1])

def rotate(rotation):
    shell("wm", "user-rotation", "lock", rotation)
    for _ in range(6):
        a, b, c, d = bounds(nodes()[0])
        if ((c - a) > (d - b)) == (rotation == 1):
            return
    raise AssertionError(f"Window did not rotate to {rotation}")

def gesture_back():
    assert shell("settings", "get", "secure", "navigation_mode").strip() == b"2"
    a, b, c, d = bounds(nodes()[0])
    y = (d + b) // 2
    shell("input", "touchscreen", "swipe", a + 15, y, a + (c - a) // 3, y, 300)

def capture(name):
    data = call("exec-out", "screencap", "-p")
    assert data.startswith(b"\x89PNG\r\n\x1a\n") and len(data) > 12000
    (folder / f"gym-trainer-{name}.png").write_bytes(data)

assert shell("getprop", "ro.kernel.qemu").strip() == b"1", "Use an emulator, not a physical device"
assert shell("getprop", "ro.build.version.sdk").strip() == b"36", "Use an API 36 emulator"
assert shell("getprop", "sys.boot_completed").strip() == b"1", "Wait for Android to finish booting"
sp.run([str(root / "gradlew"), "--console=plain", "--quiet", *(
    ["--offline"] if args.offline else []
), ":app:testDebugUnitTest", ":app:assembleDebug", ":app:lintDebug"], cwd=root, check=True)
apk = str(root / "app/build/outputs/apk/debug/app-debug.apk")
if args.upgrade_from:
    call("install", "-r", "-d", str(args.upgrade_from.resolve(strict=True)))
    older_version = installed_version()
    assert shell("pm", "clear", app).strip() == b"Success"
    launch()
    tab("Fuel")
    tap("Add meal")
    field(0, "Upgrade fixture")
    field(1, "12")
    tap("Save")
    expect("Upgrade fixture", "12 g protein logged (1/1 entries)")
    call("install", "-r", apk)
    assert installed_version() > older_version, "The fixture APK must be an older preview build"
    launch()
    tab("Fuel")
    expect("Upgrade fixture", "12 g protein logged (1/1 entries)")
    print("PASS: journal survived an in-place preview APK upgrade.")
else:
    call("install", "-r", apk)
assert shell("pm", "clear", app).strip() == b"Success"
shell("cmd", "statusbar", "collapse")
launch()
expect("Build your plan", "Daily check-in")
tab("Progress")
expect("0 workouts", "0 working sets", "Finish a workout to see your actual sets, reps and load here.")
tab("Today")
tap("Set up my plan")
expect("Train your way", "Training days per week")
tap("Build muscle")
tap("Get stronger")
preset_label = "Use the recommended program preset"
tap(preset_label, scroll=True)
try:
    rotate(1)
    expect("Train your way", "Get stronger")
finally:
    rotate(0)
    shell("wm", "user-rotation", "free")
expect("Train your way", "Get stronger")
tap("Save training plan", scroll=True)
expect("Use", "2 days per week")
tap("Cancel")
tap(preset_label, scroll=True)
rotate(1)
rotate(0)
shell("wm", "user-rotation", "free")
tap("Get stronger")
tap("Build muscle")
tap("Save training plan", scroll=True)
expect("Daily check-in")
capture("today")
if "Start workout" in labels(nodes()):
    session = {b"1": "Full body A", b"3": "Full body B", b"5": "Full body C"}[shell("date", "+%u").strip()]
    tap("Start workout")
else:
    tap("See training week")
    tap("View workout", scroll=True)
    session = "Full body A"
exercise = "Hip thrust" if session == "Full body B" else "Leg press"
expect(session, exercise, "0 working sets logged")
rest = int(re.search(r"(\d+)s rest", "\n".join(labels(nodes())))[1])
capture("workout")
tap("Log set", scroll=True)
field(0, "201", clear=True)
tap("Save")
expect(f"Log {exercise}", "201")
field(0, "8", clear=True)
field(1, "12", clear=True)
tap("Save")
expect("Rest timer:", "Notify")
timer = next(t for t in labels(nodes()) if t.startswith("Rest timer:"))
minutes, seconds = map(int, timer.split()[-1].split(":"))
assert rest - 15 <= minutes * 60 + seconds <= rest, timer
assert b"pkg=" + app.encode() not in shell("dumpsys", "notification")
tap("Notify")
tap("t allow", substring=True)
expect("Rest timer:", "Notify", "1 working set logged")
assert "Rest between working sets" not in shell("dumpsys", "notification", "--noredact").decode()
try:
    rotate(1)
    expect(session, "Rest timer:")
finally:
    rotate(0)
    shell("wm", "user-rotation", "free")
tap("Notify")
tap("Allow")
expect("Rest timer:", "Dismiss")
dump = shell("dumpsys", "notification", "--noredact").decode()
assert "android.app.Notification$ProgressStyle" in dump and "Rest between working sets" in dump
shell("input", "keyevent", "KEYCODE_HOME")
shell("cmd", "statusbar", "expand-notifications")
time.sleep(1)
capture("rest-timer")
shell("cmd", "statusbar", "collapse")
launch()
expect(session, "Rest timer:")
tap("Dismiss")
assert "Rest between working sets" not in shell("dumpsys", "notification", "--noredact").decode()
tap("Log set", scroll=True)
tap("Save")
expect("2 working sets logged")
shell("am", "force-stop", app)
launch()
if "Resume workout" not in labels(nodes()):
    tap("See training week")
tap("Resume workout", scroll=True)
expect("2 working sets logged", "12 kg")
tap("Finish & save workout", scroll=True)
tap("Finish workout")
expect("1 workout", "2 working sets", "Workout history")
tap("View logged sets", scroll=True)
expect(exercise, "12 kg", "3 RIR")
if args.back_key:
    shell("input", "keyevent", "KEYCODE_BACK")
else:
    gesture_back()
expect("Workout history")
tap("Recovery check-in")
field(0, "7.5")
field(1, "72")
tap("Save")
tab("Fuel")
tap("Add meal")
field(0, "Dal bowl")
field(1, "24")
field(2, "450")
tap("Save")
expect("Dal bowl", "24 g protein", "450 kcal")
tap("Add meal")
field(0, "Rice")
field(2, "250")
tap("Save")
expect("24 g protein logged (1/2 entries)", "700 kcal logged (2/2 entries)")
tap("Earlier", substring=True)
expect("0 meals logged")
tap("Newer", substring=True)
expect("Dal bowl")
tab("Library")
tap("All muscles")
tap("Chest")
tap("Apply filters")
expect("5 movements", "Dumbbell bench press")
tap("Technique & alternatives", scroll=True)
expect("How to do it", "Common mistakes", "Primary:", "Secondary:")
capture("technique")
tab("Library")
tap("Best exercises by body part")
expect("Best by body part", "#1", "Dumbbell bench press")
capture("rankings")
tap("Full gym")
tap("Bodyweight")
tap("Show recommendations")
expect("Push-up")
assert "Dumbbell bench press" not in labels(nodes())
tap("View technique", scroll=True)
shell("input", "keyevent", "KEYCODE_BACK")
expect("Best by body part")
tab("Fuel")
tap("Diet calculator & meal ideas")
expect("Before you calculate", "Indian meal examples")
capture("nutrition")
tap("I am 18 or older and none of the exclusions above apply")
tap("Enter calculator inputs")
field(0, "30")
field(1, "175")
field(2, "75")
shell("input", "keyevent", "KEYCODE_BACK")
tap("Select an original equation", scroll=True)
tap("Original male equation")
tap("Calculate")
expect("Estimated daily intake", "Maintenance: 2038 kcal", "With adjustment: 2138 kcal", "Protein: 120 g")
tap("OK")
tab("Train")
tap("Physique guides", scroll=True)
expect("V-taper emphasis")
capture("physique")
tab("Progress")
tap("Recovery guide")
expect("Prioritize sleep")
capture("recovery")
shell("input", "keyevent", "KEYCODE_BACK")
expect("1 workout")
tap("Recovery history", scroll=True)
expect("7.5 h sleep", "72 kg")
capture("progress")
shell("am", "force-stop", app)
launch()
expect("SESSION LOGGED", session, "2 logged meals")
try:
    shell("cmd", "uimode", "night", "yes")
    shell("settings", "put", "system", "font_scale", "2.0")
    assert b"Night mode: yes" in shell("cmd", "uimode", "night")
    assert shell("settings", "get", "system", "font_scale").strip() == b"2.0"
    expect("SESSION LOGGED")
    tab("Fuel")
    expect("24 g protein logged (1/2 entries)", "700 kcal logged (2/2 entries)")
    tap("Add meal", scroll=True)
    expect("Save", "Cancel")
    tap("Cancel")
finally:
    shell("settings", "put", "system", "font_scale", "1.0")
    shell("cmd", "uimode", "night", "no")
shell("rm", "-f", temp)
back_input = "back key (edge gesture not covered)" if args.back_key else "edge-back gesture"
print(f"PASS: API 36 main flows, preset rotation, process restart, dark mode, large text, {back_input}, rest permissions, rankings, calculator, guides, and journal totals.")
