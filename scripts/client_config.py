"""Points the client's config.json at the desktop's game files and servers, for scripts/run-nostalre.sh,
as the Android app does for the device (GameConfig.kt). Everything else in it stays as the client wrote it.
Usage: client_config.py <client checkout> <game data> <out> renewal|classic
"""
import configparser, json, os, shutil, sys
client, data, out = sys.argv[1], sys.argv[2], sys.argv[3]
path = os.path.join(client, "config.json")
sample = os.path.join(client, "config.sample.json")
config = json.load(open(path if os.path.exists(path) else sample))
# GRFs in DATA.INI order (data.grf alone without one), then official_data.grf when it is there and DATA.INI does not
# name it, as the Android app does (GameDir.archives); the client's first archive wins too
ini = configparser.ConfigParser()
ini.read(os.path.join(data, "DATA.INI"))
listed = [(k, v) for k, v in ini["Data"].items() if k.isdigit()] if ini.has_section("Data") else []
names = [name for _, name in sorted(listed, key=lambda kv: int(kv[0]))]
names = names or ["data.grf"]
if os.path.isfile(os.path.join(data, "official_data.grf")) and "official_data.grf" not in (n.lower() for n in names):
    names.append("official_data.grf")
config["grf_paths"] = [os.path.join(data, name) for name in names]
config["bgm_path"] = os.path.join(data, "BGM")
# the pinned client's folder, the first archive's: its System and SystemEN tables (map titles, special pop-ups)
config["install_dir"] = os.path.dirname(os.path.normpath(config["grf_paths"][0])) if config["grf_paths"] else None
# the translation's own SystemEN tables, for what that folder's lack
english = os.path.join(data, "english", "data")
config["table_dirs"] = [english] if os.path.isdir(english) else []
# loose files over the GRFs, as the Android app gives them (LooseFiles): game-data/data first, then the English
# text (english/: nostalre-english import ... game-data/english/data) under it.
# Their names are CP949 bytes spelled as Latin-1 (grf-server's convention); the client wants the Korean
# itself, so it reads a mirror of symlinks under decoded names, rebuilt each run so removed files go too.
# The Classic world reads its own small set of texts (import-classic) over the common one.
classic = [os.path.join(data, "english", "classic", "data")] if sys.argv[4] == "classic" else []
layers = [d for d in (os.path.join(data, "data"), *classic, english) if os.path.isdir(d)]
mirror = os.path.join(out, "nostalre-data")
shutil.rmtree(mirror, ignore_errors=True)
for loose in layers:
    for root, _, files in os.walk(loose):
        for name in files:
            source = os.path.join(root, name)
            rel = os.path.relpath(source, loose)
            try:
                rel = rel.encode("latin-1").decode("cp949")
            except (UnicodeEncodeError, UnicodeDecodeError):
                pass  # already plain or real Unicode
            link = os.path.join(mirror, rel)
            if os.path.lexists(link):
                continue  # an earlier layer has it
            os.makedirs(os.path.dirname(link), exist_ok=True)
            os.symlink(source, link)
config["data_dir"] = mirror if layers else None
config["era"] = sys.argv[4]
config["login_servers"] = [{"name": "nostalRE", "host": "127.0.0.1", "port": 6900}]
# a scripted run logs in and enters its character by itself (the hub's solo launch)
char_id = os.environ.get("NOSTALRE_CHAR_ID")
user, password = os.environ.get("NOSTALRE_USER", "tester"), os.environ.get("NOSTALRE_PASS", "tester")
# the accounts these scripts make (make-db.sh --test-account) are GMs
config["game_master"] = True
config["solo"] = {"username": user, "password": password, "char_id": int(char_id)} if char_id else None
# every packet both ways goes to out/logs/nostalre-client.log, so a problem can be read back at once;
# NOSTALRE_TRACE=0 logs only the unhandled ones
trace = os.environ.get("NOSTALRE_TRACE") != "0"
config.setdefault("debug", {})["trace_packet"] = "all" if trace else "unhandled"
config["trace_packets_send"] = config["trace_packets_recv"] = trace
json.dump(config, open(path, "w"), indent=2)
