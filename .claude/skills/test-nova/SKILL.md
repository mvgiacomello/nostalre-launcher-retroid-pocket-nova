---
name: test-nova
description: Run the end-to-end test on the connected Retroid Pocket Nova in the separate test app, look at its screenshots, and report. Use when asked to test on the device, or before an install after changes to the client, the hub or the servers.
---

# Test on the Nova

1. The Nova is on USB, unlocked, and no nostalRE runs on it. The test takes over the screen for about five minutes: say so
   and ask first if someone may be playing.
2. `make test-device` builds the test app and runs. With a test app already built:
   `make test-device APK=out/com.nostalre.nova.test.apk`.
3. Read `summary.txt` in the folder it prints. If it failed, give that folder to the `log-reader` agent.
4. **Look at every screenshot**, also after a pass. Look for missing or black textures, cut-off or overlapping windows,
   Korean text, a character drawn as nothing, an empty dialog.
5. Report pass or fail, what you saw in the screenshots, and the folder.

A new entry in `tests/device/known-missing.txt` needs proof that kRO's data lacks the file, with the reason beside it. It
is not a way to make the test pass.
