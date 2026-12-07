#!/usr/bin/env python3
"""uiautomator helpers for the e2e walkthrough scripts.

All commands talk to the device that ANDROID_SERIAL selects through adb (the scripts never
pass `-s`, so adb applies the selection; without it adb uses the single connected device).
Every adb invocation is preceded by `adb wait-for-device` and retried when the flaky local adb
daemon reports the device offline. The UI is read with `uiautomator dump`, never from
screenshots: the app window carries FLAG_SECURE, so screenshots are black.

Commands:
  texts                print every text and content-desc, one per line
  nodes                print all interesting nodes (text/desc/clickable) with bounds
  has <regex>          exit 0 when any node's text or desc matches the regex
  wait <regex> <secs>  poll `has` until it matches or the timeout passes (exit 1)
  tap <regex>          tap the center of the first node whose text/desc matches;
                       the tap targets its nearest clickable ancestor when there is one
  focus                print `dumpsys window` mCurrentFocus and isKeyguardShowing
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from typing import Optional

# adb's mDNS discovery is not needed here, and its zero-config driver has been seen aborting
# the adb daemon; keep it off when this helper runs outside the walkthrough scripts.
os.environ.setdefault("ADB_MDNS", "0")

ADB = os.environ["ANDROID_HOME"] + "/platform-tools/adb"
DUMP_PATH = "/sdcard/pigy-ui.xml"


def sh(*args):
    return subprocess.run(args, capture_output=True)


def adb(*args):
    """Runs an adb command, restarting the daemon and retrying when the device drops offline."""
    last = None
    for _ in range(3):
        sh(ADB, "wait-for-device")
        last = sh(ADB, *args)
        err = (last.stderr or b"").decode("utf-8", "replace")
        if "offline" in err or "device not found" in err or "cannot connect to daemon" in err:
            sh(ADB, "kill-server")
            sh(ADB, "start-server")
            time.sleep(1)
            continue
        return last
    return last


def dump() -> Optional[ET.Element]:
    """Dumps the current window hierarchy; retries while uiautomator reports busy."""
    for _ in range(3):
        adb("shell", "uiautomator", "dump", DUMP_PATH)
        x = adb("exec-out", "cat", DUMP_PATH)
        try:
            root = ET.fromstring(x.stdout)
            if root.tag == "hierarchy":
                return root
        except ET.ParseError:
            pass
        time.sleep(1)
    return None


def node_label(el):
    return (el.get("text") or "") + "\n" + (el.get("content-desc") or "")


def find(root, pattern):
    rx = re.compile(pattern, re.I)
    for el in root.iter("node"):
        label = node_label(el)
        if label and rx.search(label):
            return el
    return None


def bounds_center(el):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", el.get("bounds") or "")
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def cmd_texts():
    root = dump()
    if root is None:
        sys.exit(1)
    for el in root.iter("node"):
        for part in (el.get("text"), el.get("content-desc")):
            if part:
                print(part)


def cmd_nodes():
    root = dump()
    if root is None:
        sys.exit(1)
    for el in root.iter("node"):
        text = el.get("text") or ""
        desc = el.get("content-desc") or ""
        click = el.get("clickable")
        if text or desc or click == "true":
            cls = (el.get("class") or "").split(".")[-1]
            print(
                "text=%r desc=%r click=%s cls=%s bounds=%s"
                % (text, desc, click, cls, el.get("bounds"))
            )


def cmd_has(pattern):
    root = dump()
    if root is None or find(root, pattern) is None:
        sys.exit(1)


def cmd_wait(pattern, timeout):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        root = dump()
        if root is not None and find(root, pattern) is not None:
            sys.exit(0)
        time.sleep(1.0)
    sys.exit(1)


def cmd_tap(pattern):
    root = dump()
    if root is None:
        sys.exit(1)
    el = find(root, pattern)
    if el is None:
        sys.exit(1)
    # Compose buttons expose the label as a non-clickable child of the clickable container;
    # tap the nearest clickable ancestor when there is one, else the node itself.
    parents = {child: parent for parent in root.iter() for child in parent}
    target = el
    node = el
    while node is not None:
        if node.get("clickable") == "true":
            target = node
            break
        node = parents.get(node)
    center = bounds_center(target)
    if center is None:
        sys.exit(1)
    adb("shell", "input", "tap", str(center[0]), str(center[1]))
    sys.exit(0)


def cmd_focus():
    out = adb("shell", "dumpsys", "window").stdout.decode("utf-8", "replace")
    for line in out.splitlines():
        if "mCurrentFocus" in line or "isKeyguardShowing" in line:
            print(line.strip())


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    cmd = sys.argv[1]
    if cmd == "texts":
        cmd_texts()
    elif cmd == "nodes":
        cmd_nodes()
    elif cmd == "has" and len(sys.argv) == 3:
        cmd_has(sys.argv[2])
    elif cmd == "wait" and len(sys.argv) >= 3:
        timeout = float(sys.argv[3]) if len(sys.argv) > 3 else 20.0
        cmd_wait(sys.argv[2], timeout)
    elif cmd == "tap" and len(sys.argv) == 3:
        cmd_tap(sys.argv[2])
    elif cmd == "focus":
        cmd_focus()
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
