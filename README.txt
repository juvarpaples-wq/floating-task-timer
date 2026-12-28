FLOATING TASK TIMER for Android
===============================

Install
-------
1. Copy FloatingTaskTimer.apk to your phone (Android 7 or newer) and tap it.
2. Allow "Install unknown apps" for the app you opened it from.
3. Allow notifications (needed for the alarm when the app is closed).

Use
---
- Name the task, pick 5/15/25/50 min or type hours and minutes, press Start.
- "Always on top" shows a floating bubble over other apps.
  Allow "Display over other apps" when asked. If it is greyed out:
  Settings > Apps > Task Timer > menu (3 dots) > Allow restricted settings.
- Bubble: tap = start/pause, hold = open app, drag = move.
- The alarm rings until you dismiss it (up to 60 seconds on Android 8+).
- Keyboard, if connected: Space = start/pause, Escape = reset.

Rebuild
-------
Run build.sh on Ubuntu 24.04 (packages are listed inside it).
Keep signing.keystore private and safe: updates must be signed with the same key.
