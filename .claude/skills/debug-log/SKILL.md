---
name: debug-log
description: Find the cause of a problem seen in nostalRE Nova (a disconnect, crash, stuck window, wrong server behaviour) from logs, then reproduce it off the device and fix it with a test. Use when something in the game looks or behaves wrong; for something invisible or a missing texture use debug-missing-texture.
---

# From a symptom to a fix

1. **Get the logs.** From the hub (*Logs*), from a device test's folder, or with a debug build:
   `adb exec-out run-as com.nostalre.nova cat files/client.log`. Reading is fine; write nothing to the app.
2. **Read them** with the `log-reader` agent.
3. **Reproduce at the lowest level:**
   - drawn wrong or missing: `make run` with the same game files, or `make run-script SCRIPT=<file>` (the steps are at the
     top of `client/client/src/script.rs`)
   - a packet or login: `make test-integration`, whose session probe talks to real servers
   - an NPC, item or server setting: `make run-servers`, or `make test-component TESTS=tests.component.test_servers`
   - the hub, saves or start-up: `make test-unit-kotlin`
4. **Write the failing test**, then the smallest fix in the right repository.
5. Run `gate-runner`. If only the device can confirm it, say so.
