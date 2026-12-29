# english/: the translation importer

`nostalre-english` turns a ROenglishRE checkout and rAthena's data into the files the client reads. The app runs it on the
device, `game-data/README.md` shows it on a computer.

- `needed` lists the files of the repository to download, `import` writes the common folder, `import-classic` the small one that
  lies over it in the Classic world.
- Input is untrusted and changes without notice: a missing or odd file is a message, never a panic. `src/lua.rs` and
  `src/lub.rs` read Lua source and bytecode without running it.
- Output replaces its folder whole, in one step, and only a folder that it wrote itself.
- Texts are CP949 or plain ASCII, and file names are CP949 bytes spelled as Latin-1, as in the archives.
- **No real translation in the tests.** The fixtures in `tests/fixtures` are invented rows in the real format.

`tests/golden.rs` compares every byte with `tests/fixtures/expected`. When a change is meant, update the expected files and
read their diff. Run `make test-unit-rust` and `make test-component TESTS=tests.component.test_english`.
