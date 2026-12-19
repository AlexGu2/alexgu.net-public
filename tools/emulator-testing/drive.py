"""Helper for driving the test emulator: tap things by their text, type, take screenshots (saved in ./out)."""
import os
import re
import subprocess
import time

ADB = os.path.join(os.environ["LOCALAPPDATA"], "Android", "Sdk", "platform-tools", "adb.exe")
HERE = os.path.dirname(os.path.abspath(__file__))
SCRATCH = os.path.join(HERE, "out")  # screenshots and generated files; git ignores this folder
os.makedirs(SCRATCH, exist_ok=True)
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")


def adb(*args, check=True, timeout=60):
    result = subprocess.run([ADB, "-s", "emulator-5554", *args], capture_output=True, timeout=timeout, env=ENV)
    if check and result.returncode != 0:
        raise RuntimeError(result.stderr.decode(errors="replace"))
    return result.stdout


def screenshot(name):
    path = os.path.join(SCRATCH, name + ".png")
    with open(path, "wb") as handle:
        handle.write(adb("exec-out", "screencap", "-p"))
    return path


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml").decode("utf-8", errors="replace")
    found = []
    for node in re.findall(r"<node [^>]*>", xml):
        def attribute(name):
            match = re.search(name + r'="([^"]*)"', node)
            return match.group(1) if match else ""
        bounds = re.findall(r"\d+", attribute("bounds"))
        if len(bounds) == 4:
            x1, y1, x2, y2 = map(int, bounds)
            found.append({
                "text": attribute("text"),
                "desc": attribute("content-desc"),
                "clickable": attribute("clickable") == "true",
                "center": ((x1 + x2) // 2, (y1 + y2) // 2),
                "bounds": (x1, y1, x2, y2),
            })
    return found


def visible_texts():
    return [n["text"] or n["desc"] for n in nodes() if n["text"] or n["desc"]]


def find(fragment, exact=False):
    for node in nodes():
        label = node["text"] or node["desc"]
        if label and ((label == fragment) if exact else (fragment.lower() in label.lower())):
            return node
    return None


def tap_at(x, y):
    adb("shell", "input", "tap", str(x), str(y))


def tap(fragment, exact=False, wait=1.0):
    node = find(fragment, exact)
    if node is None:
        raise RuntimeError("Nothing on screen says %r. Screen has: %s" % (fragment, visible_texts()[:25]))
    tap_at(*node["center"])
    time.sleep(wait)


def wait_for(fragment, seconds=30):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if find(fragment):
            return True
        time.sleep(1)
    return False


def type_text(text):
    adb("shell", "input", "text", text.replace(" ", "%s"))
    time.sleep(0.5)


def key(code):
    adb("shell", "input", "keyevent", str(code))
    time.sleep(0.5)
