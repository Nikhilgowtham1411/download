#!/bin/sh
# Builds the Android injected script and the extension content script from shared/overlay.js
cd "$(dirname "$0")/.."
{
  echo "window.__GRAB_SEND__ = function (p) { try { GrabBridge.grab(JSON.stringify(p)); } catch (e) {} };"
  cat shared/overlay.js
} > android/app/src/main/assets/grab.js
{
  cat extension/content_head.js
  cat shared/overlay.js
} > extension/content.js
