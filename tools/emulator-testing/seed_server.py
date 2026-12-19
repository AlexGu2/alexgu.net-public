"""Loads made-up pictures spread over several years into a TEST server, the way the phone's app would."""
import datetime
import json
import os
import sys
import urllib.request

import drive

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8081"
MEDIA = os.path.join(drive.SCRATCH, "testmedia")
VIDEO_NUMBERS = {5, 20, 45}


def call(method, path, body=None, content_type="application/json"):
    request = urllib.request.Request(BASE + path, data=body, method=method, headers={"Content-Type": content_type})
    with urllib.request.urlopen(request) as reply:
        return json.loads(reply.read() or b"{}")


def taken_at(n):
    now = datetime.datetime.now()
    if n <= 3:
        when = now - datetime.timedelta(hours=n)
    elif n <= 6:
        when = now - datetime.timedelta(days=1, hours=n)
    elif n <= 12:
        when = now - datetime.timedelta(days=n * 2)
    elif n <= 24:
        when = datetime.datetime(2026, 1 + (n - 13) % 9, 3 + (n % 20), 14, 30)
        when = min(when, now - datetime.timedelta(days=30))
    elif n <= 40:
        when = datetime.datetime(2025, 1 + (n - 25) % 12, 2 + n % 25, 11, 15)
    elif n <= 52:
        when = datetime.datetime(2024, 1 + (n - 41) % 12, 5 + n % 20, 16, 45)
    else:
        when = datetime.datetime(2023, 3 + (n - 53) % 9, 7 + n % 18, 9, 5)
    return int(when.timestamp() * 1000)


def main():
    video_path = os.path.join(MEDIA, "video.mp4")
    if not os.path.exists(video_path):  # fetched from the virtual phone once, then reused, so the phone need not be running
        drive.adb("pull", "/sdcard/Movies/test_video_1.mp4", video_path)
    with open(video_path, "rb") as handle:
        video = handle.read()
    for n in range(1, 61):
        is_video = n in VIDEO_NUMBERS
        name = ("VID_%04d.mp4" if is_video else "IMG_%04d.jpg") % n
        with open(os.path.join(MEDIA, "full_%d.jpg" % n), "rb") as handle:
            content = (video + bytes([n])) if is_video else handle.read()
        meta = {"name": name, "size": len(content), "takenAt": taken_at(n), "mimeType": "video/mp4" if is_video else "image/jpeg"}
        started = call("POST", "/api/uploads", json.dumps(meta).encode())
        call("PUT", "/api/uploads/%s?offset=0" % started["uploadId"], content, "application/octet-stream")
        finished = call("POST", "/api/uploads/%s/finish" % started["uploadId"], b"")
        with open(os.path.join(MEDIA, "thumb_%d.jpg" % n), "rb") as handle:
            call("PUT", "/api/items/%d/thumbnail" % finished["id"], handle.read(), "image/jpeg")
    print("seeded", call("GET", "/api/health", None).get("items"), "items into", BASE)


main()
