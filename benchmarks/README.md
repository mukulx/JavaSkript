# Benchmarks

Scripts that measure JavaSkript on a real Paper or Folia server. Copy one into `plugins/JavaSkript/scripts` of a **test server** and start it. Each result is a line with `BENCH` in the console, and `BENCH done` comes last.

- `server/ServerBench.java`: scheduler, events, databases, config, text and items
- `server/CompileBench.java`: compiling, loading, reloading and unloading, and whether unloaded scripts leave memory. It uses the scripts in `scripts/examples`
- `server/ServerCheck.java`: checks that the results are right, not how long they take

Compare two versions one after the other on the same machine, and more than once.

## Tests with players

`bot/Bot.java` is a player without graphics. It speaks the protocol with the server's own classes, so the same code joins every version from 1.21.11 to 26.4.1. It sees dialogs, menus, sidebars, bars, entities, chat and sounds, and can press, click and type.

- `bot/BeforeJoinCheck.java`: every dialog before joining. Needs `bot/scripts/JoinTestScript.java` and `JoinTestSecond.java` on the server
- `bot/ExamplesCheck.java`: all bundled examples, with `modules.economy` enabled in the mode `builtin`. Start with a new server, because it checks what happens on the first join
- `bot/LeakCheck.java`: scripts with unused dialog buttons leave memory when they unload, and their old buttons do nothing. Needs `bot/scripts/LeakTestScript.java`
- `bot/SafeCheck.java`: typed text is shown as typed in every kind of text. Needs `bot/scripts/SafeTestScript.java`
- `bot/AbilityCheck.java`: eats, blocks, wears, flies and digs with items that have abilities. Needs `bot/scripts/AbilityTestScript.java`, and `before` or `after` as its last argument: run it again with `after` once the server was restarted
- `bot/HologramCheck.java`: holograms that spin, slide, grow and are clicked, drawn from the packets like the game does it. Needs `bot/scripts/HologramTestScript.java`, and the log of the server as its third argument. Run it with `after` as its last one once the server was restarted
- `bot/HologramLoad.java`: what many moving holograms cost, on Paper. Needs the same script, and their number as the last argument
- `bot/MoreCheck.java`: the helpers no example uses. Needs `bot/scripts/MoreTestScript.java`

Only use a **private test server** with `online-mode=false`, as bots have no account. The checks send commands to its console through a pipe:

```bash
mkfifo in; tail -f in | java -jar paper.jar nogui          # in the folder of the server

CP="$(ls versions/*/*.jar):$(find libraries -name '*.jar' | tr '\n' ':')"
mkdir -p botclasses
javac -proc:none -d botclasses -cp "$CP" <JavaSkript>/benchmarks/bot/*.java
java -cp "botclasses:$CP" ExamplesCheck 25565 in paper     # or folia
```

Each check is a line with `ok` or `FAILED`.
