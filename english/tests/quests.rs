//! What the client makes of the quest texts and the tables beside its archive, and how a Classic world's differ.

mod common;

use common::*;
use nostalre_english::{import, import_classic};
use nostalre_formats::lua_source::{LuaValue, globals};
use nostalre_formats::lua_table::{QuestDisplay, parse_questid2display};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};

struct Imported {
    _tmp: tempfile::TempDir,
    renewal: PathBuf,
    classic: PathBuf,
}

fn imported() -> Imported {
    let tmp = tempfile::tempdir().unwrap();
    let (renewal, classic) = (tmp.path().join("data"), tmp.path().join("classic"));
    import(&checkout(), &rathena(), &renewal).expect("imports");
    import_classic(&checkout(), &rathena(), &classic).expect("imports for Classic");
    Imported {
        _tmp: tmp,
        renewal,
        classic,
    }
}

fn quests(out: &Path) -> HashMap<u32, QuestDisplay> {
    parse_questid2display(&fs::read(out.join("questid2display.txt")).unwrap())
}

#[test]
fn every_server_quest_has_an_english_title() {
    let imported = imported();
    for out in [&imported.renewal, &imported.classic] {
        let quests = quests(out);
        for id in [1, 2300, 3331] {
            let title = &quests[&id].title;
            assert!(!title.is_empty() && title.is_ascii(), "{id}: {title}");
        }
    }
}

#[test]
fn korean_quests_are_replaced_and_english_ones_kept() {
    let quests = quests(&imported().renewal);
    assert_eq!(quests[&1].title, "Ransom");
    assert_eq!(quests[&1].description, "Turtle");
    assert_eq!(quests[&1208].title, "Look out, Raccoon!");
    assert_eq!(
        quests[&1208].description,
        "Feed the raccoons,\n\"all\" of them."
    );
    assert_eq!(quests[&1208].summary, "");
    // its title was English and stays, as does its art
    assert_eq!(quests[&2000].title, "Lost Cat");
    assert_eq!(quests[&2000].icon_name, "ico_cat");
    // a `#` would end the field and shift every record after it
    assert_eq!(
        quests[&2000].description,
        "Ask [Officer] about today's _1 cat"
    );
    assert_eq!(quests[&3331].summary, "Reset at 04:00");
}

#[test]
fn classic_takes_the_pre_renewal_texts_first() {
    let quests = quests(&imported().classic);
    assert_eq!(quests[&1].title, "Ransom (classic)");
    assert_eq!(quests[&2001].title, "A Letter (classic)");
    // Korean in the pre-renewal list
    assert_eq!(quests[&4000].title, "Renewal's words");
    assert_eq!(quests[&4000].description, "In English");
}

#[test]
fn a_classic_import_holds_only_what_differs() {
    let imported = imported();
    let names = paths(&imported.classic);
    assert!(names.iter().all(|n| !n.contains('/')), "{names:?}");
    // the description table the client reads first says what the older game does
    let skills = |out: &Path| read(&out.join("skilldesctable_renewal.txt"));
    assert!(skills(&imported.renewal).contains("Renewal _text_"));
    assert!(skills(&imported.classic).contains("SM_BASH#\nBash\nOld text\n#\n"));
    assert!(!skills(&imported.classic).contains("Renewal _text_"));
}

#[test]
fn classic_items_say_what_the_older_game_does() {
    let imported = imported();
    let out = &imported.classic;
    let names = read(&out.join("idnum2itemdisplaynametable.txt"));
    assert!(names.contains("501#Red Potion#\n"), "{names}");
    let desc = read(&out.join("idnum2itemdesctable.txt"));
    assert!(desc.contains("501#\nPre-Renewal text\n#\n"), "{desc}");
    // "..." there
    assert!(desc.contains("502#\nOrange \"juice\"\n"), "{desc}");
}

/// How many entries the client finds in one of the tables beside the archive
fn entries(out: &Path, file: &str, name: &str) -> usize {
    let source = fs::read(out.join("SystemEN").join(file)).unwrap();
    match globals(&source).remove(name) {
        Some(LuaValue::Table(table)) => table.entries.len(),
        other => panic!("{file}: {name} is {other:?}"),
    }
}

const TABLES: [(&str, &str); 4] = [
    ("mapInfo.lub", "mapTbl"),
    ("spopup.lub", "popuptbl"),
    ("achievements.lub", "achievement_tbl"),
    ("titletable.lub", "title_tbl"),
];

#[test]
fn the_client_reads_the_tables_beside_the_archive() {
    let imported = imported();
    for (file, name) in TABLES {
        assert_eq!(entries(&imported.renewal, file, name), 1);
    }
}

/// The real thing, when there is a checkout of the pinned translation: `ROENGLISHRE=<checkout> cargo test`
#[test]
fn the_pinned_translation_covers_the_servers_quests() {
    let Some(checkout) = std::env::var_os("ROENGLISHRE") else {
        eprintln!("skipped: ROENGLISHRE names no ROenglishRE checkout");
        return;
    };
    let db = Path::new(env!("CARGO_MANIFEST_DIR")).join("../server/db");
    let tmp = tempfile::tempdir().unwrap();
    type Import =
        fn(&Path, &Path, &Path) -> Result<nostalre_english::Report, nostalre_english::ImportError>;
    for (era, run) in [("re", import as Import), ("pre-re", import_classic)] {
        let (db, out) = (db.join(era), tmp.path().join(era));
        run(Path::new(&checkout), &db, &out).unwrap();
        if era == "re" {
            let found = TABLES.map(|(file, name)| entries(&out, file, name));
            assert!(found[0] > 1000 && found.iter().all(|&n| n > 5), "{found:?}");
        }
        let quests = quests(&out);
        let ids: Vec<u32> = fs::read_to_string(db.join("quest_db.yml"))
            .unwrap()
            .lines()
            .filter_map(|line| line.strip_prefix("  - Id: ")?.trim().parse().ok())
            .collect();
        assert!(ids.len() > 2000);
        let korean = |t: &str| t.chars().any(|c| ('\u{ac00}'..='\u{d7a3}').contains(&c));
        let bad: Vec<_> = ids
            .iter()
            .filter(|id| {
                quests
                    .get(id)
                    .is_none_or(|q| q.title.is_empty() || korean(&q.title))
            })
            .collect();
        assert!(bad.is_empty(), "{era}: {bad:?}");
    }
}
