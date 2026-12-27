# Benchmarks

Scripts that measure JavaSkript on a real Paper or Folia server. Copy one into `plugins/JavaSkript/scripts` of a **test server** and start it. Each result is a line with `BENCH` in the console, and `BENCH done` comes last.

- `server/ServerBench.java`: scheduler, events, databases, config, text and items
- `server/CompileBench.java`: compiling, loading, reloading and unloading, and whether unloaded scripts leave memory. It uses the scripts in `scripts/examples`
- `server/ServerCheck.java`: checks that the results are right, not how long they take

Compare two versions one after the other on the same machine, and more than once.
