"""The ways into the project stay in step: the Makefile, the VS Code menu, the CI workflow, the docs' links, and
Claude's agents and skills. Each is easy to forget when a script or a target changes."""
import json
import re
import unittest

from tests.lib.env import ROOT, SCRIPTS, run

MAKEFILE = (ROOT / "Makefile").read_text()
TARGETS = set(re.findall(r"^([a-zA-Z0-9_-]+):.*?## ", MAKEFILE, re.M))
MENU = json.loads((ROOT / ".vscode" / "launch.json").read_text(encoding="utf-8"))
WORKFLOW = (ROOT / ".github" / "workflows" / "ci.yml").read_text()


def tracked(*patterns):
    """This repository's files, ones not committed yet included"""
    out = run(["git", "-C", ROOT, "ls-files", "--cached", "--others", "--exclude-standard", "--", *patterns]).stdout
    return sorted({ROOT / line for line in out.splitlines() if (ROOT / line).is_file()})


def menu_commands():
    """Every command of the menu, a picked option written out"""
    options = {i["id"]: i.get("options", [""]) for i in MENU["inputs"]}
    for entry in MENU["configurations"]:
        commands = [entry["command"]]
        for name in re.findall(r"\$\{input:(\w+)\}", entry["command"]):
            commands = [c.replace("${input:%s}" % name, o) for c in commands for o in options[name]]
        yield from commands


def make_targets(text):
    return {t for line in re.findall(r"\bmake ((?:[a-z][a-z0-9-]*(?: |$|\n))+)", text) for t in line.split()}


class Make(unittest.TestCase):
    def test_help_lists_every_target(self):
        phony = set(re.search(r"^\.PHONY:((?:.*\\\n)*.*)", MAKEFILE, re.M).group(1).replace("\\", " ").split())
        self.assertEqual(phony, TARGETS)
        listed = re.sub(r"\x1b\[[0-9]*m", " ", run(["make", "-C", ROOT, "help"]).stdout)
        self.assertEqual([t for t in TARGETS if not re.search(r"^ *%s  " % t, listed, re.M)], [])

    def test_every_script_is_reachable(self):
        """From make, the menu, or another script or doc that says when to use it"""
        inner = {"common.sh"}
        entry = MAKEFILE + "\n".join(menu_commands())
        lost = [s.name for s in tracked("scripts/*.sh") if s.name not in inner and s.name not in entry]
        # the parts the targets call
        texts = "".join(p.read_text(encoding="utf-8") for p in tracked("scripts/*.sh"))
        self.assertEqual([n for n in lost if f"scripts/{n}" not in texts], [])

    def test_the_scripts_it_runs_exist(self):
        for name in re.findall(r"scripts/([\w.-]+\.sh)", MAKEFILE + "".join(menu_commands()) + WORKFLOW):
            self.assertTrue((SCRIPTS / name).is_file(), name)


class Menu(unittest.TestCase):
    def test_every_target_has_an_entry_and_every_entry_a_target(self):
        used = set().union(*(make_targets(c) for c in menu_commands()))
        self.assertEqual(used, TARGETS)

    def test_names_are_unique_and_groups_have_a_header(self):
        names = [c["name"] for c in MENU["configurations"]]
        self.assertEqual(len(names), len(set(names)))
        places = [(c["presentation"]["group"], c["presentation"]["order"]) for c in MENU["configurations"]]
        self.assertEqual(len(places), len(set(places)))
        for group in {g for g, _ in places}:
            header = next(c for c in MENU["configurations"] if c["presentation"] == {"group": group, "order": 0})
            self.assertTrue(header["command"].startswith("echo "), group)

    def test_inputs_are_defined_and_used_and_announced(self):
        used = set(re.findall(r"\$\{input:(\w+)\}", json.dumps(MENU["configurations"])))
        self.assertEqual(used, {i["id"] for i in MENU["inputs"]})
        for entry in MENU["configurations"]:
            self.assertEqual("${input:" in entry["command"], entry["name"].endswith("…"), entry["name"])


class Workflow(unittest.TestCase):
    def test_runs_what_make_ci_runs(self):
        def leaves(target):
            """A target's own parts, down to the ones with commands"""
            needs = re.search(r"^%s:([^#\n]*)" % target, MAKEFILE, re.M).group(1).split()
            return set().union(*(leaves(n) for n in needs)) if needs and target in ("ci", "test", "test-unit") else {target}

        run_by_ci = set().union(*(make_targets(line) for line in re.findall(r"run: (make .*)", WORKFLOW)))
        self.assertLessEqual(run_by_ci, TARGETS)
        self.assertEqual(leaves("ci") - run_by_ci, {"lint"})  # split over the jobs that have each tool:
        checks = {c for line in re.findall(r"scripts/lint\.sh (.*)", WORKFLOW) for c in line.split()}
        every = re.search(r"\|\| checks=\((.*?)\)", (SCRIPTS / "lint.sh").read_text()).group(1).split()
        self.assertEqual(checks, set(every))

    def test_versions_match_the_scripts(self):
        ndk = re.search(r"/ndk/([\d.]+)", (SCRIPTS / "common.sh").read_text()).group(1)
        self.assertEqual(set(re.findall(r"ndk[;/]([\d.]+)", WORKFLOW)), {ndk})
        sdk = re.search(r"compileSdk\s*=?\s*(\d+)", (ROOT / "android/app/build.gradle.kts").read_text()).group(1)
        self.assertIn(f"platforms;android-{sdk}", WORKFLOW)


class Docs(unittest.TestCase):
    PAGES = tracked("*.md", ":!android/", ":!english/")

    def test_links_lead_somewhere(self):
        broken = []
        for page in self.PAGES:
            for link in re.findall(r"\]\(([^)\s]+)\)", page.read_text(encoding="utf-8")):
                path = link.split("#")[0]
                if path and "://" not in path and not path.startswith("mailto:"):
                    target = (page.parent / path).resolve()
                    # a submodule that is not checked out has none of its pages
                    if not target.exists() and target.relative_to(ROOT).parts[0] not in ("client", "server"):
                        broken.append(f"{page.relative_to(ROOT)}: {link}")
        self.assertEqual(broken, [])

    def test_the_commands_they_name_exist(self):
        wrong = []
        for page in self.PAGES:
            code = "\n".join(re.findall(r"`+([^`]+)`+", page.read_text(encoding="utf-8")))
            wrong += [f"{page.name}: make {t}" for t in re.findall(r"^make ([a-z][a-z0-9-]*)", code, re.M) if t not in TARGETS]
            wrong += [f"{page.name}: {s}" for s in re.findall(r"scripts/[\w.-]+\.(?:sh|py)", code) if not (ROOT / s).exists()]
        self.assertEqual(wrong, [])


class Claude(unittest.TestCase):
    def front(self, path):
        text = path.read_text(encoding="utf-8")
        self.assertTrue(text.startswith("---\n"), path)
        head = text.split("---\n")[1]
        return dict(re.findall(r"^([\w-]+): (.+)$", head, re.M))

    def test_agents(self):
        agents = tracked(".claude/agents/*.md")
        self.assertTrue(agents)
        for path in agents:
            front = self.front(path)
            self.assertEqual(front["name"], path.stem)
            self.assertGreater(len(front["description"]), 60, path)

    def test_skills(self):
        skills = tracked(".claude/skills/*/SKILL.md")
        self.assertTrue(skills)
        for path in skills:
            front = self.front(path)
            self.assertEqual(front["name"], path.parent.name)
            self.assertGreater(len(front["description"]), 60, path)


if __name__ == "__main__":
    unittest.main()
