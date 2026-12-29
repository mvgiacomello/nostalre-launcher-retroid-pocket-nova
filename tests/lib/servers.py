"""rAthena's three host servers for a test: a staged copy of the tracked server data (the checkout is never written to),
a fresh database, free ports and their own logs. They can run beside the servers of scripts/run-servers.sh."""
import os
import pathlib
import random
import shutil
import socket
import sqlite3
import subprocess
import tempfile
import time

from tests.lib.env import ARTIFACTS, SCRIPTS, bash, need, run, server_bin

READY = "Map-server connected to char-server"
START_TIMEOUT = 240  # the map server reads every NPC and monster; a loaded CI runner is slow
STOP_TIMEOUT = 60


def free_ports(count):
    """Below 32768: the client's packets read a port as signed (rust-ro's i16), so the system's own free ports, which
    lie above, reach it negative"""
    held = []
    for port in random.sample(range(20000, 32000), 200):
        try:
            held.append(socket.create_server(("127.0.0.1", port)))
        except OSError:
            continue
        if len(held) == count:
            break
    ports = [s.getsockname()[1] for s in held]
    for s in held:
        s.close()
    return ports


class Servers:
    """with Servers(era) as servers: ... — login, char and map up and connected, stopped and removed after"""

    def __init__(self, era="renewal", battle="", name="servers"):
        self.era = era
        self.battle = battle
        self.name = f"{name}-{era}"
        self.bin = server_bin(era)
        need(self.bin / "map-server", f"scripts/build-server.sh host {era}")
        self.work = pathlib.Path(tempfile.mkdtemp(prefix="nostalre-test-"))
        self.data = self.work / "server"
        self.db = self.work / "db" / "ragnarok.db"
        self.logs = self.work / "logs"
        self.logs.mkdir()
        self.login_port, self.char_port, self.map_port = free_ports(3)
        self.processes = []
        try:
            self._stage()
        except BaseException:
            self.close()
            raise

    def _stage(self):
        staged = bash(f'stage_server "{self.data}"')
        assert staged.returncode == 0, staged.stdout
        made = run([SCRIPTS / "make-db.sh", "--test-account"], env={**os.environ, "RA_DB": str(self.db)})
        assert made.returncode == 0, made.stdout
        # the settings the app writes go the same way: conf/import, never the shipped files
        self.imports("login_conf.txt", f"login_port: {self.login_port}\n")
        self.imports("char_conf.txt", f"login_port: {self.login_port}\nchar_port: {self.char_port}\n")
        self.imports("map_conf.txt", f"char_port: {self.char_port}\nmap_port: {self.map_port}\n")
        if self.battle:
            self.imports("battle_conf.txt", self.battle)

    def imports(self, name, text):
        with open(self.data / "conf" / "import" / name, "a") as conf:
            conf.write(text)

    @property
    def env(self):
        # found through PATH: rAthena changes into the binary's folder when given a path
        return {**os.environ, "RA_SQLITE_DIR": str(self.db.parent), "PATH": f"{self.bin}:{os.environ['PATH']}"}

    def run_once(self, server):
        """The server's own check: load everything, connect to nothing, exit"""
        return run([server, "--run-once"], cwd=self.data, env=self.env, timeout=START_TIMEOUT)

    def start(self):
        for server, ready in (("login-server", "The login-server is ready"), ("char-server", "The char-server is ready"),
                              ("map-server", READY)):
            log = self.logs / f"{server}.log"
            with open(log, "wb") as out:
                process = subprocess.Popen([server], cwd=self.data, env=self.env, stdout=out, stderr=subprocess.STDOUT,
                                           stdin=subprocess.DEVNULL)
            self.processes.append((server, process))
            self._wait(server, process, log, ready)

    def _wait(self, server, process, log, ready):
        deadline = time.monotonic() + START_TIMEOUT
        while ready not in self.log(server):
            if process.poll() is not None:
                raise AssertionError(f"{server} exited with {process.returncode}:\n{self.log(server)[-3000:]}")
            if time.monotonic() > deadline:
                raise AssertionError(f"{server} was not ready in {START_TIMEOUT} s:\n{self.log(server)[-3000:]}")
            time.sleep(0.2)

    def log(self, server):
        path = self.logs / f"{server}.log"
        return path.read_text(errors="replace") if path.exists() else ""

    def stop(self):
        """As the app should: map, char, login, each one gone before the next, so every save has somewhere to go.
        The exit codes by server."""
        codes = {}
        for server, process in reversed(self.processes):
            process.terminate()
            try:
                codes[server] = process.wait(STOP_TIMEOUT)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
                codes[server] = "killed: it did not stop by itself"
        self.processes = []
        return codes

    def sql(self, query, *args):
        with sqlite3.connect(self.db, timeout=10) as db:
            return db.execute(query, args).fetchall()

    def close(self):
        self.stop()
        shutil.rmtree(self.work, ignore_errors=True)

    def keep_logs(self):
        dest = ARTIFACTS / self.name
        shutil.rmtree(dest, ignore_errors=True)
        shutil.copytree(self.logs, dest)
        return dest

    def __enter__(self):
        try:
            self.start()
        except BaseException:
            print(f"server logs: {self.keep_logs()}")
            self.close()
            raise
        return self

    def __exit__(self, kind, *_):
        if kind is not None:
            print(f"server logs: {self.keep_logs()}")
        self.close()


def problems(log):
    """rAthena's own errors and warnings in a log, without the ones every private server prints"""
    # about how it was started, not what it loaded: the default password, and root in a container
    known = ("Using the default user/password", "running rAthena with root privileges")
    found, lines = [], log.splitlines()
    for line, following in zip(lines, lines[1:] + [""]):
        kind = next((k for k in ("[Error]:", "[Warning]:", "[Fatal Error]:", "[SQL]: DB error", "[SQL]: Failed") if k in line), None)
        if kind and not any(k in line for k in known):
            # script errors ring the bell and give the message on the next line
            found.append(line if line.split(kind)[1].strip(" \a") or "SQL" in kind else f"{kind} {following}")
    return found
