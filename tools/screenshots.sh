#!/usr/bin/env bash
# Скриншоты ключевых экранов в демо-режиме (имитация сервера, без сети).
set -euo pipefail
: "${SIM:?SIM udid is required}"
APP="build/dd/Build/Products/Debug-iphonesimulator/Doors.app"
BUNDLE="ru.lst.doors"
OUT="build/shots"
mkdir -p "$OUT"

xcrun simctl boot "$SIM" 2>/dev/null || true
xcrun simctl bootstatus "$SIM" -b
xcrun simctl status_bar "$SIM" override --time "9:41" --batteryState charged --batteryLevel 100 \
  --cellularMode active --cellularBars 4 --wifiBars 3 || true
xcrun simctl install "$SIM" "$APP"

xcrun simctl launch "$SIM" "$BUNDLE" -demoScreen list >/dev/null; sleep 6

for mode in light dark; do
  xcrun simctl ui "$SIM" appearance "$mode" || true
  for screen in login list detail detailro settings log; do
    xcrun simctl terminate "$SIM" "$BUNDLE" 2>/dev/null || true
    xcrun simctl launch "$SIM" "$BUNDLE" -demoScreen "$screen" >/dev/null
    case "$screen" in detail|detailro|settings|log) sleep 6 ;; *) sleep 4 ;; esac
    xcrun simctl io "$SIM" screenshot --type=png "$OUT/${mode}_${screen}.png" >/dev/null
    echo "shot ${mode}_${screen}"
  done
done
ls -la "$OUT"
