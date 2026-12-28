# cit2ai

`cit2ai` (Citizens-2-AI) is a Paper plugin that lets Citizens NPCs hold in-character conversations through a local Ollama server. NPCs remember players and world facts over time, and they can perform a small set of validated in-game actions.

## Requirements

- Paper 26.3
- Java 25
- Citizens 2.0.44 or another Citizens2 build that exposes the public Citizens API
- A reachable Ollama server. The default URL is `http://10.10.15.145:11434`

Pull the default models before starting the Minecraft server:

```bash
ollama pull qwen3:14b
ollama pull nomic-embed-text
```

Larger chat models such as `qwen3:30b-a3b` or `mistral-small:24b` can be selected in `config.yml`.

## Build

```bash
./gradlew build
```

The deployable jar is `build/libs/cit2ai-1.0.0.jar`. Copy it into the server `plugins` folder with Citizens already installed.

## Architecture

- `AiBrainProvider` talks to Ollama over `/api/chat` and `/api/embeddings` with Java's `HttpClient`, off the main thread. The plugin registers this service with Bukkit's `ServicesManager` so other plugins can reuse the same client.
- A bounded generation queue defaults to one active request. Extra work waits, then falls back to cached lines if the queue is full or Ollama is unreachable.
- `MemoryStore` is implemented with SQLite in WAL mode. Player memories, relationship notes, and conversation turns stay separate from shared NPC/world facts. Facts are stored with `nomic-embed-text` embeddings and retrieved by cosine similarity.
- Conversation summarization runs only when the generation queue is idle.
- `NpcActionExecutor` accepts only validated actions and runs them on the Bukkit main thread after re-checking that the player and NPC are still valid and nearby.

Shared personality text lives in `plugins/cit2ai/personalities/`. Per-NPC overrides live in `plugins/cit2ai/npcs/<npc-uuid>.yml`. Several NPCs can share one personality file, or each NPC can have its own file.

## Personalities

On first startup the plugin writes two example files:

- `plugins/cit2ai/personalities/blacksmith.txt`
- `plugins/cit2ai/personalities/tavernkeeper.md`

Add or edit `.txt` and `.md` files in that folder. The personality name is the filename without the extension, so `blacksmith.txt` is assigned as `blacksmith`. `/cit2ai reload` reloads those files from disk without restarting the server.

A personality file is plain text. Write the character, speaking style, and background knowledge directly in the file.

## Per-NPC bindings

When a personality is assigned, cit2ai writes `plugins/cit2ai/npcs/<npc-uuid>.yml`:

```yaml
npc-uuid: "2b0c0d3e-...."
personality: blacksmith
display-name: Borin
waypoints:
  forge:
    world: world
    x: 12.5
    y: 64.0
    z: -8.5
```

Optional per-NPC fields:

- `personality`: filename stem of the shared personality
- `display-name`: name used in conversation
- `allowed-actions`: override the defaults from `config.yml`
- `waypoints`: named locations for the `walk_to` action
- `emotes`: override the default emote set

## Conversation flow

1. Right-click a Citizens NPC that has the `cit2ai` trait, or run `/talk <message>` near one.
2. The NPC faces the player and pauses its current navigation.
3. Chat from that player is captured through Paper's `AsyncChatEvent`. Ordinary server chat never goes to Ollama.
4. The reply is delivered privately with Adventure components unless `conversation.bystanders-hear` is enabled.
5. When the session times out, the player walks away, or the player disconnects, the NPC resumes its previous route.

## Safe actions

Ollama is asked for schema-constrained JSON:

```json
{"say":"...","action":"none","target":"","memory":{"player_note":"","world_fact":""}}
```

Allowed actions:

- `none`
- `look_at_player`
- `walk_to` using a named waypoint from the NPC binding
- `follow` for a short, distance-bounded escort
- `emote` using a configured arm swing, sound, or particle
- `give_info`

The plugin never runs console commands and never grants items or money.

## Commands

| Command | Description |
| --- | --- |
| `/talk [message]` | Start or continue a conversation with a nearby cit2ai NPC |
| `/cit2ai create <npcName> <personality> [type]` | Create a Citizens NPC, attach the trait, and bind a personality |
| `/cit2ai assign <personality> [npc]` | Attach the trait if needed and bind or swap a personality |
| `/cit2ai personality <personality> [npc]` | Same as `assign` |
| `/cit2ai personalities` | List available personality files |
| `/cit2ai attach [npc]` | Attach the `cit2ai` trait to a selected, named, or numbered NPC |
| `/cit2ai detach [npc]` | Remove the trait and the NPC binding |
| `/cit2ai reload` | Reload config, personality text files, and NPC bindings |
| `/cit2ai list` | List NPCs that have the trait |
| `/cit2ai inspect [npc] [player]` | Show personality, waypoints, and optional player memory |
| `/cit2ai memory list [npc] [player]` | List world facts and optional player memories |
| `/cit2ai memory clear player <player>` | Clear one player's memories |
| `/cit2ai memory clear npc <npc>` | Clear one NPC's memories |
| `/cit2ai status` | Show Ollama reachability, queue state, and loaded personalities |

NPC arguments accept a Citizens id, UUID, or name. If omitted, the command uses the selected NPC, then the nearest cit2ai NPC.

Tab completion includes subcommands and personality filenames.

## Permissions

| Permission | Default | Description |
| --- | --- | --- |
| `cit2ai.talk` | true | Talk with cit2ai NPCs |
| `cit2ai.admin` | op | All administration commands |
| `cit2ai.admin.create` | op | Create NPCs with a personality |
| `cit2ai.admin.assign` | op | Attach, detach, assign, or swap personalities |
| `cit2ai.admin.reload` | op | Reload config and personality files |
| `cit2ai.admin.memory` | op | Inspect or clear memories |
| `cit2ai.admin.inspect` | op | List NPCs, inspect state, and list personalities |

## `config.yml` reference

| Key | Default | Meaning |
| --- | --- | --- |
| `ollama.base-url` | `http://10.10.15.145:11434` | Ollama server URL |
| `ollama.chat-model` | `qwen3:14b` | Chat model name |
| `ollama.embedding-model` | `nomic-embed-text` | Embedding model name |
| `ollama.think` | `false` | Whether thinking models should emit reasoning |
| `ollama.connect-timeout-ms` | `3000` | HTTP connect timeout |
| `ollama.request-timeout-ms` | `45000` | HTTP request timeout |
| `ollama.temperature` | `0.7` | Sampling temperature |
| `ollama.max-output-tokens` | `256` | `num_predict` cap |
| `ollama.max-context-tokens` | `4096` | `num_ctx` cap |
| `ollama.max-prompt-chars` | `12000` | Prompt character cap |
| `queue.max-active-generations` | `1` | Concurrent Ollama generations |
| `queue.max-queued-generations` | `8` | Waiting generations before fallback |
| `conversation.timeout-seconds` | `45` | Idle session timeout |
| `conversation.max-distance` | `8.0` | Maximum talk distance |
| `conversation.player-cooldown-ms` | `1500` | Per-player generation cooldown |
| `conversation.bystanders-hear` | `false` | Whether nearby players hear replies |
| `follow.duration-seconds` | `8` | Maximum follow time |
| `follow.max-distance` | `10.0` | Maximum follow distance |
| `memory.database-file` | `memory.db` | SQLite file inside the plugin folder |
| `defaults.allowed-actions` | all safe actions | Used when an NPC binding does not override actions |
| `fallback-lines` | short stall lines | Used when Ollama is busy or unreachable |

## Other plugins

```java
AiBrainProvider brain = Bukkit.getServicesManager().load(AiBrainProvider.class);
MemoryStore memory = Bukkit.getServicesManager().load(MemoryStore.class);
```
