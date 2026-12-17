# gq-lite

<p align="center">
  <a href="https://github.com/xdfkenny/gq-lite/actions/workflows/ci.yml"><img src="https://github.com/xdfkenny/gq-lite/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://adoptium.net/"><img src="https://img.shields.io/badge/Java-17%2B-ED8B00.svg" alt="Java 17+" /></a>
  <a href="https://asm.ow2.io/"><img src="https://img.shields.io/badge/ASM-shaded%20javaagent-5382A1.svg" alt="ASM Java Agent" /></a>
</p>

> Lightweight `-javaagent` for GlobalQuake 1.1.2 that cuts idle CPU load by ~12× so low-spec hardware can run it 24/7 without overheating.

**gq-lite** attaches to GlobalQuake 1.1.2 at JVM startup and rewrites five classes in memory as they load using ASM. Nothing inside the GlobalQuake installation directory is modified, updates cannot silently revert it, and if GlobalQuake's bytecode ever changes the agent logs `not patched` and lets GlobalQuake start unmodified.

---

## Features

- **Low-cost UI defaults** — caps frame rate (`fps=10`), disables cinema mode, antialiasing, archived earthquake circles, and dead stations in memory without permanently clobbering `ui.properties`.
- **Distance-based station pruning** — drops stations farther than `stationMaxKm` (default `4000` km) from home before they are built, projected, or painted. **Earthquakes, alerts, sounds, and countdowns are untouched**: every global earthquake still appears on the map and in the list.
- **Skip idle ring projections** — stops GlobalQuake from re-projecting selection rings on every camera move for stations outside an active event.
- **Zero-cost packet trace bypass** — eliminates the ~600 KB/s packet-to-string formatting performed on the network thread when trace logging is off.
- **Automatic primary-server return (`ReturnHome`)** — when GlobalQuake fails over to a backup server during a proxy restart, a background thread polls the primary every `homeCheckSeconds` (default `60` s) for a valid Java object stream and closes the backup socket so GlobalQuake reconnects home automatically.
- **Swing slider safety** — clamps values below 10 passed into GlobalQuake's `JSlider(10, 200, fpsIdle)` so sub-10 FPS configs (e.g. `fps=5`) do not crash the Settings window.

---

## Architecture

```mermaid
graph LR
  JVM["GlobalQuake 1.1.2 JVM · -javaagent:gq-lite.jar"] --> AGENT["LiteAgent.premain"]
  AGENT --> CFG["LiteConfig · gqlite.properties"]
  AGENT --> TRANS["LiteTransformer · ASM bytecode hooks"]
  TRANS -->|"patches 5 classes"| LITE["Lite runtime callbacks · CPU & station filter"]
  AGENT --> HOME["ReturnHome thread · primary server probe"]
```

### Measured impact

Isolated profile (1016×760 window, same proxy, 8,501 stations, steady state):

| Configuration | Steady-state CPU |
|---|---|
| Stock GlobalQuake 1.1.2 (60 FPS, cinema mode, antialiasing) | **1.44 cores** |
| `gq-lite` without station filter | 0.15–0.20 cores |
| `gq-lite` defaults (`fps=10`, `stationMaxKm=4000`) | **0.10–0.13 cores** (~12× lower) |
| 2007 Core 2 laptop (1,456/8,501 stations, `fps=5`) | **0.22–0.36 cores (11–18 %)** vs 100 % stock |

---

## Repository layout

```text
src/java/net/globalquake/lite/
  LiteAgent.java                -javaagent entry point and instrumentation registration
  LiteConfig.java               gqlite.properties parser, validation, and tri-state keep handling
  LiteTransformer.java          ASM class rewriter for the five GlobalQuake 1.1.2 targets
  Lite.java                     runtime callbacks invoked by patched classes + periodic CPU log
  ReturnHome.java               background primary-server availability monitor
tests/java/net/globalquake/lite/
  LiteConfigTest.java           standalone Java unit tests (zero external test dependencies)
tools/
  extract-classes.py            extracts GlobalQuake classes from GlobalQuake.exe for compile-time classpath
build.ps1                       compiles and shades ASM into a self-contained build/gq-lite.jar
gqlite.properties               documented default configuration
Start GlobalQuake Lite.cmd      Windows launcher attaching gq-lite.jar
```

---

## Getting started

### Prerequisites

| Tool | Version | Used for |
|---|---|---|
| JDK | 17+ (Temurin 21 verified) | compiling the agent (`--release 17`) and running tests |
| Python | 3.10+ | `tools/extract-classes.py` during build |
| ASM jars | `asm.jar` + `asm-tree.jar` | shaded into `gq-lite.jar` by `build.ps1` |
| GlobalQuake | 1.1.2 | compile-time class extraction (`GlobalQuake.exe`) and runtime target |

### Build and run

```powershell
git clone https://github.com/xdfkenny/gq-lite.git && cd gq-lite

# Build self-contained agent jar (and optionally copy to %APPDATA%\GlobalQuake\plugins)
powershell -ExecutionPolicy Bypass -File .\build.ps1 -AsmDir <path-to-asm-jars> -Install

# Launch GlobalQuake with the agent attached
"Start GlobalQuake Lite.cmd"
```

Verify active patches in `%APPDATA%\GlobalQuake\gq-lite.log`:

```text
[gq-lite] installed: fps=10, antialiasing=false, cinemaMode=false, archivedQuakes=false, ...
[gq-lite] patched net.globalquake.ui.UISettings
[gq-lite] 60 s: cpu 0.11 cores (1% of 16), stations 1456/8501
```

---

## Configuration

Place `gqlite.properties` in `%APPDATA%\GlobalQuake\` (or pass `-Dgqlite.config=<file>`). Every key is optional; `keep` leaves GlobalQuake's own value untouched.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | `false` leaves GlobalQuake completely unmodified |
| `fps` | `10` | frame rate cap (`0` keeps GlobalQuake's setting) |
| `antialiasing` / `cinemaMode` / `archivedQuakes` | `false` | high-cost map rendering toggles |
| `faults` / `cityIntensities` / `shakemaps` | `keep` | optional map overlays |
| `hideDeadStations` | `true` | hides stations not delivering data |
| `stationMaxKm` | `4000` | max station distance from home (`0` keeps all stations) |
| `skipRings` / `skipPacketTrace` | `true` | skip idle ring projections and disabled trace stringification |
| `returnHome` / `homeCheckSeconds` | `true` / `60` | automatic return from backup server to primary |
| `reportSeconds` | `60` | interval for CPU/station lines in `gq-lite.log` (`0` disables) |

---

## Development

| Area | Command |
|---|---|
| Config unit tests | `javac --release 17 -encoding UTF-8 -d build/test-classes src/java/net/globalquake/lite/LiteConfig.java tests/java/net/globalquake/lite/LiteConfigTest.java && java -ea -cp build/test-classes net.globalquake.lite.LiteConfigTest` |
| Python helper check | `python -m py_compile tools/extract-classes.py` |
| Full agent JAR build | `powershell -ExecutionPolicy Bypass -File .\build.ps1` |

---

## Known limitations

- Stations dropped by `stationMaxKm` cannot be opened in a station monitor window (raise `stationMaxKm` or set `0` to keep all stations).
- Clicking **Apply** inside GlobalQuake's settings dialog persists the currently active in-memory values to `ui.properties`.

## License and attribution

Released under the [MIT License](LICENSE). gq-lite is an independent add-on for
[GlobalQuake](https://github.com/xspanger3770/GlobalQuake) 1.1.2 (MIT License,
Copyright (c) 2023 xspanger3770) and is not affiliated with the GlobalQuake
project.

---

<p align="center">
  <sub>gq-lite · Bytecode-level performance agent for GlobalQuake 1.1.2.</sub>
</p>
