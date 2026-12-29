# bridge/: grf-server

One C++ file that serves files out of the player's GRF archives over HTTP on 127.0.0.1, for the hub's pictures. The game does
not use it: the client reads the archives itself.

- Archives and requests are untrusted: check every length and offset, allow no `..`, listen on the loopback only.
- Names are CP949 bytes spelled as Latin-1, any case. The first archive that has a file wins, and loose files win over all.
- `mixcrypt.h` decrypts entries of the older archive format.

`make test-unit-cpp` builds and runs `tests/unit/cpp/bridge_test.cpp`, and
`make test-component TESTS=tests.component.test_bridge` asks the real program over HTTP. Both make their own small archives.
