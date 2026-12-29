//! nostalre-english import <ROenglishRE checkout> <rAthena db/re> <out data dir>
//! nostalre-english import-classic <ROenglishRE checkout> <rAthena db/pre-re> <out data dir>   (a second folder, read
//!   over the first: the texts that differ in a pre-renewal world)
//! nostalre-english needed <GitHub tree listing JSON>   (prints the checkout paths the import reads)

use nostalre_english::{ImportError, import, import_classic};
use serde::Deserialize;
use std::path::Path;
use std::process::ExitCode;

const USAGE: &str = "usage: nostalre-english import <ROenglishRE checkout> <rAthena db/re> <out dir>
       nostalre-english import-classic <ROenglishRE checkout> <rAthena db/pre-re> <out dir>
       nostalre-english needed <tree.json>
  <out dir>: a dedicated folder, replaced whole by each import (never the game's data/ folder)
  <checkout>: a full checkout, or the files `needed` lists (a sparse clone misses compatibility art)";

#[derive(Deserialize)]
struct Tree {
    #[serde(default)]
    truncated: bool,
    tree: Vec<TreeEntry>,
}

#[derive(Deserialize)]
struct TreeEntry {
    path: String,
    #[serde(rename = "type")]
    kind: String,
}

fn needed(listing: &Path) -> Result<String, String> {
    let text =
        std::fs::read_to_string(listing).map_err(|e| format!("{}: {e}", listing.display()))?;
    let tree: Tree =
        serde_json::from_str(&text).map_err(|e| format!("{}: {e}", listing.display()))?;
    if tree.truncated {
        return Err(format!(
            "{}: tree listing truncated, cannot tell every file",
            listing.display()
        ));
    }
    let blobs: Vec<&str> = tree
        .tree
        .iter()
        .filter(|e| e.kind == "blob")
        .map(|e| e.path.as_str())
        .collect();
    Ok(nostalre_english::select::needed_in_listing(&blobs)
        .iter()
        .map(|p| format!("{p}\n"))
        .collect())
}

type Import = fn(&Path, &Path, &Path) -> Result<nostalre_english::Report, ImportError>;

fn run(import: Import, checkout: &str, db: &str, out: &str) -> Result<String, String> {
    import(Path::new(checkout), Path::new(db), Path::new(out))
        .map(|r| {
            format!(
                "copied {} files, {} items, {} skills, {} quests into {out}\n",
                r.copied, r.items, r.skills, r.quests
            )
        })
        .map_err(|e| e.to_string())
}

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let args: Vec<&str> = args.iter().map(String::as_str).collect();
    let result = match args.as_slice() {
        ["import", checkout, db, out] => run(import, checkout, db, out),
        ["import-classic", checkout, db, out] => run(import_classic, checkout, db, out),
        ["needed", listing] => needed(Path::new(listing)),
        _ => Err(USAGE.to_string()),
    };
    match result {
        Ok(text) => {
            print!("{text}");
            ExitCode::SUCCESS
        }
        Err(message) => {
            eprintln!("nostalre-english: {message}");
            ExitCode::FAILURE
        }
    }
}
