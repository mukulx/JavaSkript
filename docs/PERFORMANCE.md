# Performance

How JavaSkript stays fast with many scripts, how to find a slow one, and how to write fast ones.

---

## What the plugin does

**Loading**
- Compiled scripts are cached on disk. Only new or changed scripts are compiled.
- Scripts that need compiling are compiled off the main thread, on up to 4 threads. Scripts that do not mention each other's classes share one compiler run.
- `/js reload`, `/js load` and `/js restart` for all scripts work through them a few per tick, so the server keeps ticking. For a moment, some scripts are not loaded yet. `@LoadAfter` order is kept.
- At startup, and through `ScriptManager.reloadAllScripts()`, scripts load in one go.

**Events**
- `@EventHandler` methods that are called often switch from reflection to a direct call.

**Storage**
- `config.set(...)` changes memory at once and writes the file in the background shortly after. `config.save()` still writes immediately. Everything is written when a script unloads or the server stops, but a crash can lose the last fraction of a second.
- Script databases use SQLite's write-ahead log. Next to `name.db` there can be `name.db-wal` and `name.db-shm`. Stop the server before copying a database, or copy all three files. After a power loss the last few writes can be missing, but the database stays intact.

**Text**
- Recently used texts are remembered instead of parsed again.

To measure the plugin itself on your own server, see [`benchmarks/`](../benchmarks/).

---

## Built-in Script Profiler & Benchmarking

JavaSkript includes a built-in profiler to pinpoint performance bottlenecks without external plugins.

### Live Session Profiling
Start a profiling session for 60 seconds (or custom duration):
```text
/js profile start 120
```
This records call frequencies, average latencies, lag spikes (max execution time), and total CPU consumption across all scripts.

Outside of a session, metrics are still collected in the background. Every call is counted, but once an event handler has run 1,000 times only one call in 64 is timed, and its total is estimated from those. A rare lag spike can therefore be missing from **Max**. During a session every call is timed, so start one when you are looking for spikes. Tasks and commands are always timed.

To view the top bottlenecks across the entire server:
```text
/js profile top 10
# Or quick alias:
/js timings
```

Output:
```text
=== Top Slowest Handlers (Profile) ===
  #1 [EVENT] pvp/CombatLog.java :: EntityDamageByEntityEvent
     Calls: 2,450 | Avg: 0.08 ms | Max: 1.82 ms | Total: 196.00 ms
  #2 [TASK] examples/HologramExample.java :: runTimer
     Calls: 1,200 | Avg: 0.03 ms | Max: 0.45 ms | Total: 36.00 ms
```

### Inspecting a Specific Script
To get a full breakdown of every listener, timer, and command inside a single script:
```text
/js profile pvp/CombatLog
```

### Exporting Full Reports
Export a timestamped text report to `plugins/JavaSkript/profiles/profile-YYYY-MM-DD_HH-mm-ss.txt`:
```text
/js profile dump
```

### Synthetic Benchmarks (`/js benchmark <script>`)
To benchmark any script immediately without waiting for real players:
```text
/js benchmark pvp/CombatLog 50000
```
Outputs clean color-coded benchmark metrics:
- **Grade:** A+ / A (Green), B (Yellow), C (Gold), F (Red)
- **Throughput:** Operations / second (e.g. 3,200,000 ops/sec)
- **Avg Latency:** Average execution duration in microseconds and milliseconds
- **P99 Latency:** 99th percentile latency spike measurement
- **Min / Max:** Minimum and maximum latency recorded
- **Footprint:** Bytecode size in RAM and source code size on disk

---

## Tips for script authors

1. **Do little in busy events.** `PlayerMoveEvent` runs many times per second for every player. Check the cheapest condition first and return early.
2. **Keep slow work off the main thread.** Use `executeQueryAsync` and `executeUpdateAsync` for databases, and an async task for web requests.
3. **Do not run tasks every tick** if every 10 or 20 ticks is enough.
4. **Group config changes** with `config.batch(...)`.
5. **Keep `onEnable` short.** It runs on the main thread and cannot be split over several ticks.
6. **Only add the dependencies you need.** Each one makes compiling slower.
