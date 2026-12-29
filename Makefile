# Everything this repository can do, by name: `make help`. The work itself is in scripts/; the CI workflow and the
# VS Code menu run these same targets (tests/unit/test_entry_points.py keeps the three in step).
SHELL := /bin/bash
.DEFAULT_GOAL := help

# the project's own Python once `make setup` made it (PyYAML for the table generators), else the system's
PYTHON := $(shell [ -x out/venv/bin/python3 ] && echo out/venv/bin/python3 || echo python3)
# TESTS=tests.unit.test_shell (or one test in it) runs only that
UNITTEST := $(PYTHON) -m unittest
# scripts/common.sh finds rustup's toolchain, the NDK and the SDK
WITH_ENV := source scripts/common.sh;
ERA ?= renewal
APK ?=

.PHONY: help setup venv doctor \
	build build-classic build-fast build-client build-server build-bridge build-english build-test-app build-host \
	install install-only backup-save \
	run run-servers run-script \
	test test-unit test-unit-python test-unit-rust test-unit-kotlin test-unit-cpp test-component test-integration \
	test-device test-custom-npcs test-population \
	lint lint-fast check-data generate check ci \
	upstream release

help: ## List what there is
	@awk 'BEGIN { FS = ":.*?## " } /^## / { printf "\n\033[1m%s\033[0m\n", substr($$0, 4) } /^[a-zA-Z0-9_-]+:.*## / { printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2 }' $(firstword $(MAKEFILE_LIST))

## Setup
setup: ## Prepare this checkout: submodules, Python, Rust target and components; say what else is missing
	@scripts/setup.sh

venv: out/venv/.ready ## Only the project's Python (out/venv), for the table generators

out/venv/.ready: scripts/requirements.txt
	[ -x out/venv/bin/python3 ] || python3 -m venv out/venv
	out/venv/bin/python3 -m pip install --quiet --disable-pip-version-check -r $<
	@touch $@

doctor: ## Only say what is missing
	@scripts/setup.sh --check

## Build (out/nostalre.apk)
build: ## The whole app: servers, bridge, English importer, client, APK
	scripts/build-apk.sh

build-classic: ## The whole app with the pre-renewal servers too
	scripts/build-apk.sh --classic

build-fast: ## The APK around the native parts as last built (Kotlin or data changes)
	scripts/build-apk.sh --skip-native

build-client: ## The client, then the APK
	scripts/build-apk.sh --only client

build-server: ## The servers, then the APK
	scripts/build-apk.sh --only server

build-bridge: ## The bridge, then the APK
	scripts/build-apk.sh --only bridge

build-english: ## The English importer, then the APK
	scripts/build-apk.sh --only english

build-test-app: ## The separate test app (out/com.nostalre.nova.test.apk) test-device installs
	scripts/build-apk.sh --app-id com.nostalre.nova.test --app-name "nostalRE Test"

build-host: ## What the tests run on this machine: servers of both eras, bridge, importer, session probe
	scripts/build-server.sh host renewal
	scripts/build-server.sh host classic
	scripts/build-bridge.sh host
	$(WITH_ENV) cargo build --quiet --locked --manifest-path english/Cargo.toml
	$(WITH_ENV) cd "$$CLIENT" && cargo build --quiet --locked -p nostalre-network --example session_probe

## On the Nova (USB)
install: ## Build, back the save up, install over the app that is there
	scripts/build-nova.sh --install

install-only: ## The same with the APK as last built
	scripts/build-nova.sh --install-only

backup-save: ## Copy the device's save into backups/
	scripts/backup-save.sh

## Play and try on this machine (game files in game-data/)
run: ## Servers and client on the desktop (ERA=classic for the pre-renewal world)
	NOSTALRE_ERA=$(ERA) scripts/run-nostalre.sh

run-servers: ## Only the servers (ERA=classic)
	NOSTALRE_ERA=$(ERA) scripts/run-servers.sh

run-script: ## The client playing a script, with screenshots (SCRIPT=file)
	scripts/run-nostalre-script.sh "$(SCRIPT)"

## Test (docs/testing.md); TESTS=tests.unit.test_shell runs a part of the Python ones
test: test-unit test-component test-integration ## Every level that needs neither the device nor game files

test-unit: test-unit-python test-unit-cpp test-unit-rust test-unit-kotlin ## Units: Python, C++, Rust, Kotlin

test-unit-python: ## The scripts, the device test's logic, this Makefile
	$(UNITTEST) $(or $(TESTS),discover -s tests/unit -t .)

test-unit-cpp: ## The bridge, and the server's own unit tests when it has any
	cmake -S tests/unit/cpp -B out/build/bridge-tests -G Ninja > /dev/null
	cmake --build out/build/bridge-tests
	ctest --test-dir out/build/bridge-tests --output-on-failure
	@$(WITH_ENV) build="$$OUT/build/server-host"; \
	if [ ! -f "$$RATHENA/src/test/CMakeLists.txt" ]; then echo "this server has no unit tests of its own"; \
	elif [ ! -f "$$build/build.ninja" ]; then echo "SKIPPED: the server's unit tests (make build-host first)"; [ "$$TEST_STRICT" != 1 ]; \
	else cmake --build "$$build" --target population-tests && ctest --test-dir "$$build" --output-on-failure; fi

test-unit-rust: ## The client's and the English importer's tests
	$(WITH_ENV) cargo test --quiet --locked --manifest-path english/Cargo.toml
	$(WITH_ENV) cd "$$CLIENT" && cargo test --quiet --locked --workspace

test-unit-kotlin: ## The app's JVM tests
	$(WITH_ENV) cd android && ANDROID_HOME="$$SDK" ./gradlew --quiet testDebugUnitTest

test-component: build-host ## Each program by itself: servers of both eras, database, bridge, importer
	$(UNITTEST) $(or $(TESTS),discover -s tests/component -t .)

test-integration: build-host ## Real servers of both eras: the client's network code plays, the app's supervisor runs them
	$(UNITTEST) $(or $(TESTS),discover -s tests/integration -t .)

test-device: ## End to end on the Nova, in a separate test app (APK=file to test one already built)
	scripts/test-nova.sh $(if $(APK),--apk "$(APK)")

test-custom-npcs: ## This fork's NPC services on local servers
	scripts/test-custom-npcs.sh

test-population: ## The population engine on local servers
	scripts/test-population.sh

## Check
lint: ## Static checks: shell, workflows, Python, JSON, Rust, Android (CHECKS="shell json" runs only those)
	scripts/lint.sh $(CHECKS)

lint-fast: ## The ones that take seconds
	scripts/lint.sh shell shellcheck actionlint python json rustfmt

check-data: ## The tables generated from the server's data match it
	scripts/check-generated.sh

generate: ## Write those tables anew, after a change in server/ (the packet table too: make build-host first)
	scripts/check-generated.sh --write

check: lint check-data test ## Every check that needs neither the device nor game files

ci: check build-classic ## All that CI runs: the checks, then the app with both worlds

## Publish and follow
upstream: ## What the projects we follow have that we do not; changes nothing
	scripts/upstream-status.sh

release: ## A release's files in out/release/, from committed code (TAG=nova-vX.Y.Z checks it, UNSIGNED=1 works without the key)
	scripts/release.sh $(if $(TAG),--tag "$(TAG)") $(if $(UNSIGNED),--allow-unsigned)
