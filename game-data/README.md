# Game data

For playing nostalRE on the desktop (`scripts/run-nostalre.sh`), put your own game files here, laid out like the
Android app's game folder. They are not part of this repository and are never committed.

What goes in, where it comes from and what is lost without each piece: see
[Install](../README.md#install) in the main README. In
short, the kRO 2025-07-16 client folder as it is ([WARP0716](https://github.com/CrazyBebop/WARP0716)'s WARPGATE
downloader fetches it), plus ROenglishRE's `official_data.grf` and the English text in its own folder:

```
game-data/
├── DATA.INI            optional: 1=data.grf, 2=official_data.grf
├── data.grf
├── official_data.grf
├── System/
├── SystemEN/
├── BGM/
├── data/               kRO's loose files (they win over the English text)
└── english/            the English text, written by the importer (see below)
    ├── data/
    └── classic/data/   optional: the texts that differ in the Classic world
```

The English text, from a ROenglishRE checkout (`english/` is the importer the Android app runs too):

```sh
cargo run --release --manifest-path english/Cargo.toml -- import <ROenglishRE checkout> server/db/re game-data/english/data
cargo run --release --manifest-path english/Cargo.toml -- import-classic <ROenglishRE checkout> server/db/pre-re game-data/english/classic/data
```

It replaces the folder it writes whole: never give it one of your own.
