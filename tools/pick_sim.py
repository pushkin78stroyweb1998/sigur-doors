#!/usr/bin/env python3
"""Выбирает доступный симулятор iPhone с самой новой iOS (stdin: `xcrun simctl list devices available -j`)."""
import json
import re
import sys

data = json.load(sys.stdin)
best = None
for runtime, devices in data.get("devices", {}).items():
    m = re.search(r"iOS-(\d+)-(\d+)", runtime)
    if not m:
        continue
    ver = (int(m.group(1)), int(m.group(2)))
    for d in devices:
        name = d.get("name", "")
        if not d.get("isAvailable", True) or not name.startswith("iPhone"):
            continue
        # Предпочтение: обычный Pro (экран 6.1–6.3"), затем любой iPhone.
        score = 2 if re.fullmatch(r"iPhone \d+ Pro", name) else (1 if "Pro Max" not in name and "SE" not in name else 0)
        key = (ver, score)
        if best is None or key > best[0]:
            best = (key, d["udid"], name, runtime)
if not best:
    sys.exit("no iPhone simulator")
print(best[1])
print(f"{best[2]} / {best[3]}", file=sys.stderr)
