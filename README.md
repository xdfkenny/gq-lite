# gq-lite

**GlobalQuake Lite**: the same GlobalQuake 1.1.2, as a plain display of what the server
already computed, for the machine that used to sit at 100 % CPU and overheat doing it
(a 2007 Core 2 laptop with 3 GB of RAM, Windows 7).

It is a Java agent, like the Chinese countdown in `D:\dev\gq-countdown-cn`: attached with
`-javaagent`, it rewrites five classes as they load. Nothing inside the GlobalQuake folder
changes, so an update cannot silently undo it, and if GlobalQuake's bytecode ever changes
the agent says `not patched` and GlobalQuake starts unmodified.

## What GlobalQuake 1.1.2 really does

GlobalQuake does not detect earthquakes. Clusters and hypocenters arrive from the server
(`ClusterPacket`, `HypocenterDataPacket`), and so does the intensity of each station. The
client's own "analysis" only keeps the waveform of a station whose monitor window is open.

What it does do is paint. A profile of the client connected to the proxy with 8,400 stations
(JFR, 75 s, window idle on screen):

```
1.73 cores
 66 %  AWT-EventQueue-0            painting the map
 34 %  ForkJoinPool workers        the renderers paint through parallel streams
      ... of which
      ~45 %  stations renderer      projecting and antialiased-filling every station
      ~25 %  coastlines and faults  re-projected whenever the camera moves
       ~5 %  archived earthquakes   a thousand circles per frame
```

Two things make it worse than it needs to be:

- **Cinema mode** moves the map to the latest earthquake every ten seconds and re-projects
  every station and every coastline thirty times a second while it does.
- The network thread turns **every received packet into text** for a trace log that is
  switched off. The once-a-second intensity packet is a text of about 600 KB, built before
  the packet may be handled.

On the old laptop that is more work than two 2007 cores can do, at any frame rate.

## What the agent changes

All of it is optional, see [Configuration](#configuration).

1. Writes low-cost values into GlobalQuake's interface settings for this launch: frame rate
   cap 10, no cinema mode, no antialiasing, archived earthquakes off the map, dead stations
   hidden.
2. Drops the stations farther than 4,000 km from home from the list the server sends, so
   they are never built, projected or painted. **Earthquakes are not affected**: a station
   list only says where the dots are, and the agent never filters anything else. From
   Caracas that keeps about a sixth of the network: the whole of the Americas, and still
   every earthquake in the world on the map and in the list.
3. Skips the projection of the selection ring of stations outside an event. GlobalQuake
   redraws that ring for every station each time the camera moves, and only ever shows it
   on a station that is in an event.
4. Stops the packet-to-text work. The trace line gets the packet's class name instead.
5. Brings the client back to the primary server. GlobalQuake tries it once, when it
   connects: if it is down the client takes the backup server and stays there until the backup
   fails too. A proxy that restarts — a deploy, a crash — thus empties itself of its clients
   for good. On 2026-12-09 the laptop spent two hours showing the public server's 4,583
   stations while the proxy had been back after one minute. While the client is on the
   backup server the agent asks the primary every minute whether it starts a Java object
   stream; when it does, it closes the client's socket, and the client's own reconnect
   connects to the primary first, as always. (Not a rewrite: a thread that looks up
   GlobalQuake's classes by name once they exist.)

Alerts, sounds and the countdown are not touched: they are driven by the list of clusters
the server sends.

## Measured

Second GlobalQuake on this PC, isolated profile, same window (1016×760), same server, same
8,501 stations, steady state after the transfer:

| | CPU |
|---|---|
| GlobalQuake as it comes (60 FPS, cinema mode, antialiasing) | **1.44 cores** |
| gq-lite without the station filter | 0.15–0.20 cores |
| gq-lite, defaults | **0.10–0.13 cores** |
| gq-lite + the countdown agent | 0.12 cores |

About twelve times less.

On the laptop itself (two 2007 cores, 1,456 of 8,501 stations, the agent's own `cpu` lines):

| | quiet | with an earthquake on screen |
|---|---|---|
| GlobalQuake as it comes | 100 % of the machine, and still behind | |
| gq-lite at 10 FPS | 0.47–0.72 cores (25–36 %) | 0.96 cores (48 %) |
| gq-lite at 5 FPS | 0.22–0.36 cores (11–18 %) | |

The laptop runs at 5 FPS. Ten is smoother on the P and S rings and costs about twice
that; `fps` in its `gqlite.properties` decides.

## Use it on this PC

```
powershell -ExecutionPolicy Bypass -File .\build.ps1 -Install
"Start GlobalQuake Lite.cmd"
```

`-Install` copies the jar to `%APPDATA%\GlobalQuake\plugins`. The launcher starts the
usual GlobalQuake on the usual profile with the lite agent and the countdown agent; the
normal launcher keeps starting the normal GlobalQuake.

## Put it on the laptop

With the laptop on and reachable over SSH:

```
python deploy\deploy-laptop.py            install, restart GlobalQuake, report
python deploy\deploy-laptop.py --check    only report what runs there now
```

It copies the jar, `gqlite.properties` (never over an existing one) and
`deploy\start-gq-lite.bat` as `D:\GQ-Proxy\server.bat` (the previous one is kept as
`server-without-lite.bat.bak`), then restarts the "GQ Server" task and prints the agent's
lines and the JVM's CPU.

To see what the laptop shows:

```
python deploy\laptop_shot.py
```

It runs the laptop's own `tools\win_shot.py` in its interactive session through a one-shot
scheduled task and fetches the picture of GlobalQuake's window (default
`%TEMP%\gq_lite_sandbox\laptop.png`).

## Configuration

`%APPDATA%\GlobalQuake\gqlite.properties`, read once when GlobalQuake starts. Every key is
optional; the shipped file documents the defaults. Where a boolean is expected, `keep`
leaves GlobalQuake's own setting alone.

| key | default | meaning |
|---|---|---|
| `enabled` | `true` | `false` leaves GlobalQuake exactly as it is |
| `fps` | `10` | frame rate cap, `0` leaves GlobalQuake's |
| `antialiasing` | `false` | stations, clusters, earthquakes, archived earthquakes |
| `cinemaMode` | `false` | start-up and the automatic re-enable after ten idle seconds |
| `archivedQuakes` | `false` | archived earthquakes on the map (the list on the right stays) |
| `faults` | `keep` | fault lines layer |
| `hideDeadStations` | `true` | stations that are not delivering data |
| `cityIntensities`, `shakemaps` | `keep` | shown while an earthquake is on screen |
| `stationMaxKm` | `4000` | stations farther than this are dropped, `0` keeps them all |
| `skipRings` | `true` | do not project the selection ring outside an event |
| `skipPacketTrace` | `true` | do not turn received packets into text |
| `returnHome` | `true` | leave the backup server for the primary one as soon as it answers again |
| `homeCheckSeconds` | `60` | seconds between those looks at the primary server |
| `reportSeconds` | `60` | seconds between `cpu ...` lines, `0` turns them off |

The path can be overridden with `-Dgqlite.config=<file>`.

## Checking it by hand

```
type "%APPDATA%\GlobalQuake\gq-lite.log"
```

```
[gq-lite] installed: fps=10, antialiasing=false, cinemaMode=false, archivedQuakes=false, ...
[gq-lite] patched net.globalquake.ui.UISettings
[gq-lite] settings applied: ...
[gq-lite] patched net.globalquake.client.i
[gq-lite] patched net.globalquake.client.h.d.a.f
[gq-lite] patched net.globalquake.client.a
[gq-lite] 60 s: cpu 0.11 cores (1% of 16), stations 1456/8501
```

One `patched` line per class is the whole proof that the rewrite happened; a
`not patched: <class> (<reason>)` line means GlobalQuake changed and runs unmodified there.
On screen: `Cinema Mode (C): Disabled`, `Old Earthquakes (E): Hidden`, and an FPS close to
the cap.

## Limits

- The lite values live in GlobalQuake's memory, not in `ui.properties`. If the file is
  edited while a lite session runs, GlobalQuake reloads it and the agent puts the lite
  values back. Clicking **Apply** in the settings window of a lite session does write them
  to the file, because the window shows the values in memory.
- Stations dropped by the distance cannot be opened in a monitor window: the client does
  not know they exist. Raise `stationMaxKm` or set it to `0` to get them back.
- Opening the settings window and raising the FPS works for that session; the next lite
  launch starts from `gqlite.properties` again.
- The settings window builds its frame-rate slider as `JSlider(10, 200, fpsIdle)`, and Swing
  refuses a slider whose value is outside its range. With `fps = 5` the window did not open
  at all (`invalid range properties`, on the laptop on 2026-12-10). The agent hands the
  slider the nearest value it can hold: below 10 it shows 10 while the session runs at
  what `gqlite.properties` says, until **Apply** is clicked.

## Layout

```
build.ps1                    builds build\gq-lite.jar (self-contained: ASM shaded in)
gqlite.properties            the configuration, documented
Start GlobalQuake Lite.cmd   this PC
deploy\start-gq-lite.bat     launcher for the laptop (GQ only, both agents)
deploy\deploy-laptop.py      install on the laptop and report
deploy\laptop_shot.py        picture of GlobalQuake's window on the laptop
src\java\net\globalquake\lite\
  LiteAgent.java             -javaagent entry point
  LiteConfig.java            gqlite.properties
  LiteTransformer.java       the ASM rewrite
  Lite.java                  the code the patched classes call
  ReturnHome.java            the thread that brings the client back to the primary server
tools\extract-classes.py     reads GlobalQuake's classes out of its launcher, to compile against
ref\                         decompiled GlobalQuake 1.1.2 (CFR), reference only, never compiled
```
