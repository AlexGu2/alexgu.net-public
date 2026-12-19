"""Sends a real two-finger pinch (or spread) to the virtual phone's multi-touch screen."""
import os
import sys
import time

import drive

DEVICE = "/dev/input/event2"
WIDTH, HEIGHT = 1080, 2400
EV_SYN, EV_KEY, EV_ABS = 0, 1, 3
SLOT, TRACKING, X, Y, PRESSURE = 47, 57, 53, 54, 58
BTN_TOUCH = 330


def raw_x(px):
    return int(px / WIDTH * 32767)


def raw_y(py):
    return int(py / HEIGHT * 32767)


def build(start_a, end_a, start_b, end_b, steps=14, lift=True):
    lines = []

    def send(kind, code, value):
        lines.append(f"sendevent {DEVICE} {kind} {code} {value}")

    def place(slot, point):
        send(EV_ABS, SLOT, slot)
        send(EV_ABS, X, raw_x(point[0]))
        send(EV_ABS, Y, raw_y(point[1]))
        send(EV_ABS, PRESSURE, 400)

    for slot, point in ((0, start_a), (1, start_b)):
        send(EV_ABS, SLOT, slot)
        send(EV_ABS, TRACKING, 100 + slot)
        place(slot, point)
    send(EV_KEY, BTN_TOUCH, 1)
    send(EV_SYN, 0, 0)
    for step in range(1, steps + 1):
        t = step / steps
        for slot, (s, e) in ((0, (start_a, end_a)), (1, (start_b, end_b))):
            place(slot, (s[0] + (e[0] - s[0]) * t, s[1] + (e[1] - s[1]) * t))
        send(EV_SYN, 0, 0)
        lines.append("sleep 0.02")
    if lift:
        lines.extend(lift_lines())
    return "\n".join(lines) + "\n"


def lift_lines():
    lines = []
    for slot in (0, 1):
        lines.append(f"sendevent {DEVICE} {EV_ABS} {SLOT} {slot}")
        lines.append(f"sendevent {DEVICE} {EV_ABS} {TRACKING} -1")
    lines.append(f"sendevent {DEVICE} {EV_KEY} {BTN_TOUCH} 0")
    lines.append(f"sendevent {DEVICE} {EV_SYN} 0 0")
    return lines


def run(mode, factor=None):
    """
    spread / pinch: a whole gesture. spread-hold / pinch-hold: stop with the fingers still down. release: lift them.
    [factor] is how far the fingers move apart (above 1) or together (below 1); the default is a big gesture.
    """
    centre = (540, 1300)
    hold = mode.endswith("-hold")
    kind = mode.replace("-hold", "")
    if mode == "release":
        script = "\n".join(lift_lines()) + "\n"
    else:
        if factor is None:
            factor = 4.4 if kind == "spread" else 0.28
        near = (100, 60)  # each finger's distance from the centre when they are close together
        far = (near[0] * factor, near[1] * factor)
        start, end = (near, far)

        def finger(sign, offset):
            return (centre[0] + sign * offset[0], centre[1] + sign * offset[1])

        script = build(finger(-1, start), finger(-1, end), finger(1, start), finger(1, end), lift=not hold)
    path = os.path.join(drive.SCRATCH, "pinch.sh")
    with open(path, "w", newline="\n") as handle:
        handle.write(script)
    drive.adb("push", path, "/data/local/tmp/pinch.sh")
    drive.adb("shell", "sh", "/data/local/tmp/pinch.sh")


if __name__ == "__main__":
    run(sys.argv[1], float(sys.argv[2]) if len(sys.argv) > 2 else None)
    time.sleep(1.5)
    drive.screenshot("pinch_" + sys.argv[1])
