# Following upstream

| Here | Its upstream |
| --- | --- |
| This repository | `si-klyde/nostalre-launcher` |
| `client/` | `si-klyde/nostalre` |
| `server/` | `si-klyde/rathena-nostalre`, itself on `rathena/rathena` |

In each, `origin` is this project's fork and `upstream` is fetch only. `nova` is the branch we build; `main` (`nostalre` in
`server/`) follows upstream unchanged.

`make upstream` lists what they, and the forks we ported from (alvarodms's and Eppy-xDYS's), have that `nova` has not, what
would conflict, and which files need a close look. GitHub runs it every Monday (`.github/workflows/upstream.yml`) and
leaves the answer in the run's summary. It changes nothing.

About once a month:

1. **Save first.** `make backup-save`, and start from a clean tree with `make ci` passing.
2. **Submodules before the launcher.** In `client/` and `server/`: `git fetch upstream`, then merge it into `nova`. Merge,
   never rebase: others build from `nova`, and the launcher's history points to its commits.
3. **The launcher.** Merge `upstream/main` into `nova`. For the submodules keep our pointers, then move them in a commit
   of their own.
4. **Regenerate.** `make check-data` names the tables that the new server data changed. `make generate` writes them; commit the
   client's in the client.
5. **Check.** `make ci`, then `make test-device`. If the server's `sql-files/` changed, an existing save must still open:
   try a copy, not the real one.
6. **Push** the submodules, then the launcher, or CI cannot find their commits.

A fix that is not about this device goes upstream too: cut a branch from `upstream/main` (`upstream/nostalre` in
`server/`), with only that fix and its test.
