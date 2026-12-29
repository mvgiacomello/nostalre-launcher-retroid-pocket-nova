---
name: upstream-sync
description: Bring new commits from the original nostalRE projects into the nova branches of the launcher, client and server, with checks at each step. Use when asked to update from upstream or sync the fork.
---

# Sync with upstream

Follow `docs/upstreams.md`; it has the order and the reasons. Along the way:

- First say what is coming: `make upstream`, with anything that touches saves,
  packets, `sql-files/` or the app ID. Ask before a merge that changes any of these.
- In a conflict keep both intentions. Read why our side changed (`git log -p nova -- <file>`) before choosing.
- For single commits from another fork: the `port-commit` skill.
- After each repository: `make ci`. After all of them: the `test-nova` skill.
- Do not push, and do not open pull requests, unless asked.
