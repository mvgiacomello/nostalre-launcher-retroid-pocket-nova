//! The quest log's texts, `data/questid2display.txt`: records of six `#`-closed fields (id, title, icon, image,
//! description, goal). The translation's own table is an older one, partly Korean and without the later quests; its
//! OngoingQuests.lub (Lua source, what newer kRO clients read) has nearly all of them in English, and rAthena's
//! quest_db.yml a title for the rest.

use crate::lua::{Key, Lua, parse_table};
use crate::text::{cp949, has_korean, replace};
use crate::{ImportError, read_input, write};
use encoding_rs::{EUC_KR, WINDOWS_1252};
use regex::bytes::Regex;
use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;

pub const TABLE: &str = "questid2display.txt";

/// What nearly every record of the table names: no art of its own
const ICON: &[u8] = b"SG_FEEL";
const IMAGE: &[u8] = b"QUE_NOIMAGE";

const TITLE: usize = 0;

/// Title, description and goal
type Texts = [Vec<u8>; 3];

struct Quest {
    icon: Vec<u8>,
    image: Vec<u8>,
    texts: Texts,
}

/// Writes the table: the records of `table` (a questid2display.txt); for the ones missing or with Korean in them the
/// texts of `lists` (OngoingQuests files, the first with an English one wins), then the server's own title
/// (`server_titles`). How many quests it has.
pub fn write_quest_table(
    table: &[u8],
    lists: &[&Path],
    server_titles: &BTreeMap<i64, Vec<u8>>,
    out: &Path,
) -> Result<usize, ImportError> {
    let mut quests = read_table(table);
    let mut offers: BTreeMap<i64, Vec<Texts>> = BTreeMap::new();
    for path in lists {
        for (id, texts) in read_list(path)? {
            offers.entry(id).or_default().push(texts);
        }
    }
    let ids: BTreeSet<i64> = offers.keys().chain(server_titles.keys()).copied().collect();

    for id in ids {
        let quest = quests.entry(id).or_insert_with(|| Quest {
            icon: ICON.to_vec(),
            image: IMAGE.to_vec(),
            texts: Texts::default(),
        });
        // a record in English stays whole: an empty goal in it is meant
        if !quest.texts[TITLE].is_empty() && !quest.texts.iter().any(|t| has_korean(t)) {
            continue;
        }
        let offered = offers.get(&id).map_or(&[][..], Vec::as_slice);
        for (field, text) in quest.texts.iter_mut().enumerate() {
            let server = server_titles.get(&id).filter(|_| field == TITLE);
            pick(text, offered.iter().map(|t| &t[field]).chain(server));
        }
    }

    let mut data = Vec::new();
    for (id, quest) in &quests {
        let field = |text: &[u8]| replace(text, b'#', b'_');
        let [title, description, goal] = &quest.texts;
        data.extend(format!("{id}#").into_bytes());
        for (text, end) in [
            (title, "#"),
            (&quest.icon, "#"),
            (&quest.image, "#\n"),
            (description, "#\n"),
            (goal, "#\n\n"),
        ] {
            data.extend(field(text));
            data.extend_from_slice(end.as_bytes());
        }
    }
    write(&out.join(TABLE), &data)?;
    Ok(quests.len())
}

/// The first English one of `offered` in place of a `text` that is Korean or empty; without one, an empty one where
/// there is that: it hides nothing the player could read
fn pick<'a>(text: &mut Vec<u8>, offered: impl Iterator<Item = &'a Vec<u8>> + Clone) {
    if !text.is_empty() && !has_korean(text) {
        return;
    }
    let mut readable = offered.filter(|t| !has_korean(t));
    let first = readable.clone().find(|t| !t.is_empty());
    if let Some(found) = first.or_else(|| readable.next()) {
        text.clone_from(found);
    }
}

/// The records of a questid2display.txt, read as the client reads them: `//` lines are comments, line breaks around a
/// field are layout
fn read_table(data: &[u8]) -> BTreeMap<i64, Quest> {
    let body: Vec<&[u8]> = data
        .split(|&b| b == b'\n')
        .map(|line| line.strip_suffix(b"\r").unwrap_or(line))
        .filter(|line| !line.trim_ascii_start().starts_with(b"//"))
        .collect();
    let body = body.join(&b'\n');
    // no CP949 character has a `#` in it
    let fields: Vec<&[u8]> = body.split(|&b| b == b'#').map(<[u8]>::trim_ascii).collect();
    fields
        .chunks_exact(6)
        .filter_map(|record| {
            let id = std::str::from_utf8(record[0]).ok()?.parse().ok()?;
            Some((
                id,
                Quest {
                    icon: record[2].to_vec(),
                    image: record[3].to_vec(),
                    texts: [record[1], record[4], record[5]].map(<[u8]>::to_vec),
                },
            ))
        })
        .collect()
}

/// Quest id -> texts of an OngoingQuests.lub
fn read_list(path: &Path) -> Result<BTreeMap<i64, Texts>, ImportError> {
    let src = read_input(path)?;
    let Lua::Map(map) =
        parse_table(&src, "QuestInfoList").map_err(|e| ImportError::lua(path, e))?
    else {
        return Ok(BTreeMap::new());
    };
    let markup = Markup::new();
    Ok(map
        .into_iter()
        .filter_map(|(key, quest)| {
            let Key::Int(id) = key else { return None };
            let text = |field: &str| {
                let value = quest.get(field);
                let lines = match value {
                    Some(Lua::List(_)) => value.map(Lua::lines).unwrap_or_default(),
                    _ => value
                        .and_then(Lua::as_bytes)
                        .map(<[u8]>::to_vec)
                        .into_iter()
                        .collect(),
                };
                let lines: Vec<Vec<u8>> = lines.iter().map(|l| markup.plain(l)).collect();
                lines.join(&b'\n').trim_ascii().to_vec()
            };
            Some((id, [text("Title"), text("Description"), text("Summary")]))
        })
        .collect())
}

/// The newer client's links in a text (`<NAVI>label<INFO>map,x,y</INFO></NAVI>`): the older table has none, and the
/// quest log shows its text as it stands
struct Markup {
    info: Regex,
    tag: Regex,
    apostrophe: Regex,
}

impl Markup {
    fn new() -> Self {
        let regex = |pattern| Regex::new(pattern).expect("valid regex");
        Markup {
            info: regex(r"(?-u)<INFO>[^<]*(</INFO>)?"),
            tag: regex(r"(?-u)</?[A-Z]+>"),
            // Windows-1252's, which CP949 takes together with the letter after it for a rare syllable
            apostrophe: regex(r"(?-u)([A-Za-z])\x92([a-z])"),
        }
    }

    /// `line` with the links' labels alone, in CP949
    fn plain(&self, line: &[u8]) -> Vec<u8> {
        let line = self.info.replace_all(line, &b""[..]);
        let line = self.tag.replace_all(&line, &b""[..]);
        western(&self.apostrophe.replace_all(&line, &b"$1'$2"[..]))
    }
}

/// A line that is not CP949 is Western text someone typed as Windows-1252: into CP949, with plain letters and marks
/// for the ones it lacks
fn western(line: &[u8]) -> Vec<u8> {
    let (_, _, broken) = EUC_KR.decode(line);
    if !broken {
        return line.to_vec();
    }
    let (text, _, _) = WINDOWS_1252.decode(line);
    let mut plain = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '»' | '¤' => plain.push('-'),
            '…' => plain.push_str("..."),
            // a soft hyphen: only ever at a line's end here
            '\u{ad}' => {}
            'ö' => plain.push('o'),
            'ñ' => plain.push('n'),
            other => plain.push(other),
        }
    }
    cp949(&plain)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn links_keep_their_label() {
        let markup = Markup::new();
        assert_eq!(
            markup.plain(b"Go to <NAVI>[Officer]<INFO>prontera,1,2,0,000,0</INFO></NAVI> with <ITEM>Leaf<INFO>610</ITEM>."),
            b"Go to [Officer] with Leaf."
        );
        assert_eq!(
            markup.plain(b"a < b, ^FF0000red^000000"),
            b"a < b, ^FF0000red^000000"
        );
    }

    #[test]
    fn western_text_becomes_cp949_and_korean_stays() {
        let markup = Markup::new();
        assert_eq!(markup.plain(b"today\x92s work"), b"today's work");
        assert_eq!(western(b"\xbb Repeatable\x85"), b"- Repeatable...");
        assert_eq!(western(b"Pi\xf1ata\xad"), b"Pinata");
        assert_eq!(western(b"40\xb0/2"), cp949("40°/2"));
        assert_eq!(western(&cp949("퀘스트")), cp949("퀘스트"));
    }
}
