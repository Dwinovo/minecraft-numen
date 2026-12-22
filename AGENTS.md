# AGENTS.md

Instructions for coding agents working in this repository. `CONTRIBUTING.md` applies to you too: it holds the build and test commands and the verification cadence, which are not repeated here.

## Where things are

Numen is a Minecraft mod: an AI companion that is a server-side fake player (`ServerPlayer`), driven by an LLM agent loop running on the owner's client.

Mod code:

- `numen-api/`: the engine (mod `numen`, Lua namespace `numen`). It connects the libraries below to the game: the companion body, task slot, tool transport, networking, client screens, and the permission layer (`com.dwinovo.numen.api.permission`).
- `plugins/`: everything the engine loads through its plugin door. `plugins/minecraft/` is the built-in Minecraft plugin (mod `numen_minecraft`, Lua namespace `minecraft`, nested inside the engine jar): tools, tasks, instincts, bundled skills, and pathing in `plugins/minecraft/pathing`. The other directories integrate other mods and load only when the target mod is present.
- `numen-api/` and `plugins/minecraft/` each have `common` plus one directory per loader: `fabric`, and `neoforge` or `forge` depending on the branch.

Pure JVM libraries, with no Minecraft classes on their classpath. The comment at the top of each `build.gradle` says what belongs in it and what it may depend on:

- `agent/` the agent loop and event queue; `ai/` LLM transport; `mcp/` MCP client and server
- `script/` the programs she writes; `lua/` the sandboxed Lua VM
- `store/` and `db/` storage primitives; `records/` her records, memory, queue, timers and roster; `social/` contacts, groups and messages
- `permission/` the logic core of the permission layer; `ui/` the widget library

Tests are source sets of the project they test (`test`, `gametest`, `e2e`). GameTest and end-to-end runs start from the platform project, e.g. `:plugins:minecraft:neoforge:e2eTest`. `bench/` is the separate real-model evaluation; it spends API credit, so run it only when asked.

Documentation to read when it bears on the change:

- `docs/architecture-mind-model.md`: the architecture rules. Read it before changing Numen API behavior.
- `docs/adr/`: why things are the way they are, indexed by area in `docs/adr/README.md`. Look here before undoing something that seems odd.
- `docs/pathing.md`, `docs/permission-layer.md`, `docs/input-pipeline.md`, `docs/ui-design-rules.md` and the others in `docs/`: the current design of each area.

## How to write the change

Scope:

- Change only what the task asks for, on the branch you were asked to change. The maintainer ports to the other version branches, so an unrelated refactor, rename or reformat turns into conflicts on every one of them. If you notice another problem, mention it in your summary.
- Do not add abstractions or options for requirements nobody stated.
- Do not create documentation or summary files, or change `version` in `gradle.properties`, unless asked.

One cause, one implementation:

- Fix the root cause. A fallback, a try/catch that swallows an error and takes a second path, or a special case for the reported symptom hides the defect and leaves two behaviors to maintain.
- Before writing a check, a parser, a message or a helper, search for an existing one and reuse it. When you replace an implementation, delete the old one in the same change.

Boundaries:

- Machinery belongs in `numen-api/`, content in `plugins/`. `numen-api/` must not reference plugin types, function names or ids (the Minecraft plugin included). Common code must not branch on the mod loader.
- Actions that change the world or hurt an entity are decided only by the permission layer, because the owner sets those rules in one place. Do not add "may I do this" checks inside tools or tasks.
- Whatever the companion's body does must be reported to the model, which otherwise plans from a wrong picture of the world. No silent teleports or inventory edits.

Text:

- Comments say what the code does now and why, never how it used to be. Match the comment language of the surrounding file.
- Every piece of text has one reader, and the reader decides its language. For players (screens, chat and action-bar messages): a translation key in the language files, never a literal. For the model (prompts, events, receipts, tool and skill documentation) and for whoever debugs (log lines, exception messages): English, written once. Which language she speaks is told to the model in one place, the `# Speaking` section of the system prompt.

## Verify

Follow "Verification cadence" in `CONTRIBUTING.md`. What it does not say:

- Pass `--no-daemon`, and run one Gradle command at a time. The one exception is the default GameTest suite before handing in, where NeoForge (or Forge) and Fabric run in parallel.
- Generated resources (language files, block tags) are not in git. Run `datagenAll` once in a fresh checkout or worktree before GameTest, and again after changing language files; otherwise skip it.
- A GameTest run passed if it ends with `All N required tests passed`. Log lines like `[numen-task] ... FAILED(...)` are scenarios the tests set up, not failures.
- A result that varies with load or machine speed is a defect in the code under test or in the case. Find the cause; do not add retries (`attempts`, `requiredSuccesses`).
- Report failing tests as they are. Never weaken, skip or delete a test to make it pass. If a case demands more than the feature needs, say so and leave the decision to the maintainer.

In your summary, say which tests you ran with their results, and what you did not verify. Rendering defects do not show up in headless tests, so say when a visual change still needs a look in a real client.

## Commits

One-line subject `type(scope): short description`, with the description in Chinese like the existing history, one concern per commit. Put the reasoning in code comments, not in the commit body.
