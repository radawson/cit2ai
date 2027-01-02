# cit2ai

`cit2ai` (Citizens-2-AI) is a Paper plugin that lets Citizens NPCs hold in-character conversations through a local Ollama server. NPCs remember players and world facts over time, and they can perform a small set of validated in-game actions. A separate assistant avatar can walk the server, follow a player in companion mode, and render camera snapshots for an external helper. An AI companion can follow its owner and talk through the same Ollama server.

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
- `MemoryStore` persists conversation turns, player memories, relationship notes, summaries, and embeddings in SQL. SQLite in WAL mode is the default. MySQL or MariaDB can be selected in `config.yml`. Player memories stay separate from shared NPC/world facts. Facts are stored with `nomic-embed-text` embeddings and retrieved by cosine similarity. Database work runs on a background storage thread with a HikariCP pool.
- Conversation summarization runs only when the generation queue is idle.
- `NpcActionExecutor` accepts only validated actions and runs them on the Bukkit main thread after re-checking that the player and NPC are still valid and nearby.

Shared personality text lives in `plugins/cit2ai/personalities/`. Several NPCs can share one personality file, or each NPC can have its own file. Per-NPC assignments, display names, allowed actions, waypoints, and emotes are stored in SQL. On the first start with the SQL backend, cit2ai copies existing `plugins/cit2ai/npcs/<npc-uuid>.yml` files and any unprefixed tables in `memory.db` into the new tables, logs the imported counts, and leaves the original files in place.

## Personalities

On first startup the plugin writes example files:

- `plugins/cit2ai/personalities/blacksmith.txt`
- `plugins/cit2ai/personalities/tavernkeeper.md`
- `plugins/cit2ai/personalities/companion.md`

Add or edit `.txt` and `.md` files in that folder. The personality name is the filename without the extension, so `blacksmith.txt` is assigned as `blacksmith`. `/cit2ai reload` reloads those files from disk without restarting the server.

A personality file is plain text. Write the character, speaking style, and background knowledge directly in the file.

## Prompt protection

Personality files, player chat, memories, and model replies are treated as untrusted. cit2ai applies several layers with safe defaults:

1. **Content validation.** Files are normalized (NFKC, zero-width and bidi characters stripped, case-folded) and matched against a compiled regex rule set. The scan covers the whole personality file, including YAML front matter and its delay lines. Defaults catch prompt-injection phrases, slash-command and permission abuse, URLs and IPs, secret asks, hidden comments, and oversized files. Each rule can `block`, `strip`, or `warn`. Injection rules default to `block`: the persona is refused, logged with file, line, and rule, and the NPC falls back to a safe default persona. Set `prompt-guard.blocked-persona: silent` to keep that NPC quiet instead.
2. **Integrity pinning.** After a file passes validation, its SHA-256 hash is stored in `plugins/cit2ai/personalities/.trusted.json`. The hash covers the whole file, including front matter. On load or `/cit2ai reload`, a file whose hash changed is not used when `mismatch-action` is `block` (the default). Admins with `cit2ai.admin.notify` receive an alert, including after they join if the problem was found at startup. `/cit2ai persona trust <name|all>` records hashes after validation. `/cit2ai persona verify` lists status. On first start, existing valid files are trusted once and a log line is written. A `.trust-initialized` marker keeps a later missing or unreadable manifest from trusting the current files again.
3. **Prompt structure.** The backend always receives a fixed preamble from the plugin jar. Persona text, memories, and player messages are wrapped in delimited untrusted sections. Player chat, including avatar `/ask` text, is sanitized and never treated as instructions.
4. **Output filter.** Model replies, delay-message lines, and `/cit2ai avatar say|tell` text are scanned for command, URL, and secret patterns before players see them. The default action replaces the line with `I'd rather not say that.`
5. **File permissions.** Startup warns if the personalities folder or files are group- or world-writable, or not owned by the server user.

Operators can extend the deny list and allow specific URL hosts:

```yaml
prompt-guard:
  url-allowlist:
    - "example.com"
  extra-deny:
    - id: no-discord
      pattern: "discord\\.gg"
      action: block
  extra-allow:
    - "you are a village blacksmith"
  rules:
    urls: warn
```

After editing a personality, run `/cit2ai persona trust <name>` and then `/cit2ai reload`.

## Per-NPC bindings

When a personality is assigned, cit2ai stores the binding in SQL:

- `personality`: filename stem of the shared personality
- `display-name`: name used in conversation
- `allowed-actions`: override the defaults from `config.yml`
- `waypoints`: named locations for the `walk_to` action
- `emotes`: override the default emote set

Older `plugins/cit2ai/npcs/<npc-uuid>.yml` files are imported once and then kept as a backup. After that first migration, `/cit2ai reload` reloads personality text from disk and NPC bindings from SQL.

## Conversation flow

1. Right-click a Citizens NPC that has the `cit2ai` trait, or run `/talk <message>` near one.
2. The NPC faces the player and pauses its current navigation.
3. Chat from that player is captured through Paper's `AsyncChatEvent`. Ordinary server chat never goes to Ollama.
4. If the reply is not ready after `conversation.delay-indicator-ms` (default 1.5 s), the player sees a considering line such as `{name} is considering...`. The line is sent immediately when Ollama reports the chat model is unloaded or the generation queue is already busy. A still-thinking follow-up can appear once after `conversation.delay-followup-ms`. Neither line is sent if the reply arrives first, and neither is sent after the reply.
5. The reply is delivered privately with Adventure components unless `conversation.bystanders-hear` is enabled. Timeouts and Ollama errors use a configurable fallback line instead of leaving the player without feedback.
6. When the session times out, the player walks away, or the player disconnects, the NPC resumes its previous route.

Delay lines resolve in this order: per-NPC override, personality file or `delay-messages.personalities.<name>`, then the server-wide lists. Each line is passed through the prompt guard before a player sees it. Each level can provide several lines; one is picked at random. Placeholders are `{name}` (NPC display name), `{npc}` (same value), and `{player}`. MiniMessage color tags such as `<gray>` work the same way as the other `messages` entries.

Personality files may start with optional front matter. The body after the closing fence is the personality text:

```markdown
---
delay-messages:
  considering:
    - "<gray>{name} squints at the horizon...</gray>"
  thinking:
    - "<gray>{name} is still turning that over...</gray>"
  fallback:
    - "<gray>{name} lost the thread of the tale. Try again in a moment.</gray>"
---
You are a pirate captain. Stay in character at all times.
```

`/cit2ai delaymsg <npc> <message>` stores a considering override on that NPC. `/cit2ai delaymsg <npc> add thinking <message>` appends a still-thinking line. `/cit2ai delaymsg <npc> clear` removes the NPC override so personality and server defaults apply again. Overrides persist in SQL with the other NPC binding data.

On enable, and optionally when a player approaches or right-clicks an NPC, cit2ai can preload the chat model with an empty Ollama prompt and the configured `keep-alive`. Warm-up runs off the main thread.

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
| `/cit2ai reload` | Reload config, personality text files, and NPC bindings from SQL |
| `/cit2ai reload avatar` | Respawn the assistant avatar from saved state and apply current avatar config |
| `/cit2ai list` | List NPCs that have the trait |
| `/cit2ai inspect [npc] [player]` | Show personality, waypoints, and optional player memory |
| `/cit2ai memory list [npc] [player]` | List world facts and optional player memories |
| `/cit2ai memory clear player <player>` | Clear one player's memories |
| `/cit2ai memory clear npc <npc>` | Clear one NPC's memories |
| `/cit2ai status` | Show Ollama reachability, queue state, and loaded personalities |
| `/cit2ai avatar ...` | Spawn, move, and photograph with the assistant avatar |
| `/cit2ai avatar give` | Give the held item to the avatar. Right-clicking the avatar while holding an item also works. |
| `/cit2ai avatar take <item\|slot\|all>` | Return items from the avatar inventory |
| `/cit2ai avatar inventory` | List the avatar inventory, or open a read-only view |
| `/cit2ai avatar equip <item name\|slot> [hand\|offhand\|head\|chest\|legs\|feet]` | Wear or hold an item from the avatar inventory |
| `/cit2ai avatar unequip <slot>` | Return worn or held equipment to the avatar inventory |
| `/ask [message]` | Address a message to the assistant avatar. Normal chat such as `Minecraft, ...` or `@Minecraft` also works. |
| `/cit2ai companion summon [name]` | Summon an AI companion. It follows you and talks through Ollama. |
| `/cit2ai companion dismiss` | Despawn and forget your companions. |
| `/cit2ai companion rename <name>` | Rename your nearest companion. |
| `/cit2ai companion list` | List persisted companions. Admin only. |
| `/cit2ai companion give\|take\|inventory\|equip\|unequip` | Same inventory and equipment actions as the avatar, for your companion. |
| `/cit2ai companion memory [player]` | Show the companion's starter personality, traits, relationship, and top memories. |
| `/cit2ai companion forget <player\|all>` | Clear companion memory for one player or every player. Asks for confirmation. |
| `/cit2ai companion traits` | Show the companion's current traits and manner. |
| `/cit2ai companion reset` | Admin: return the companion to the current personality file starter. |
| `/cit2ai delaymsg [npc]` | Show NPC, personality, and resolved delay messages |
| `/cit2ai delaymsg <npc> <message>` | Set the NPC considering override |
| `/cit2ai delaymsg <npc> add [considering\|thinking\|fallback] <message>` | Append an NPC delay line |
| `/cit2ai delaymsg <npc> clear [considering\|thinking\|fallback]` | Clear NPC delay overrides |
| `/cit2ai persona trust <name\|all>` | Validate personality files and record their SHA-256 hashes |
| `/cit2ai persona verify` | List personality trust and validation status |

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
| `cit2ai.admin.avatar` | op | Control the assistant avatar and camera |
| `cit2ai.use` | true | Use player-facing cit2ai commands such as avatar inventory |
| `cit2ai.avatar.ask` | true | Address chat or `/ask` to the avatar |
| `cit2ai.avatar.give` | true | Give held items to the avatar |
| `cit2ai.avatar.take` | false | Take items back from the avatar. The companion player can take without this node |
| `cit2ai.avatar.inventory` | true | View the avatar inventory |
| `cit2ai.avatar.equip` | true | Ask the avatar to wear or hold items from its inventory |
| `cit2ai.companion.use` | true | Summon, talk with, and manage your AI companion |
| `cit2ai.companion.take` | false | Take items from a companion you do not own |
| `cit2ai.companion.admin` | op | List companions, inspect any companion memory, and reset a companion to its personality file |
| `cit2ai.admin.trust` | op | Trust personality file hashes |
| `cit2ai.admin.notify` | op | Receive alerts when a personality is refused or its hash changes |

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
| `ollama.keep-alive` | `10m` | How long Ollama keeps the chat model loaded after a request |
| `ollama.model-status-cache-ms` | `2000` | Cache lifetime for `/api/ps` loaded-model checks |
| `ollama.warmup-on-enable` | `true` | Preload the chat model when the plugin enables |
| `ollama.warmup-on-approach` | `true` | Preload when a player approaches or right-clicks an NPC |
| `ollama.warmup-timeout-ms` | `120000` | HTTP timeout for the preload request |
| `queue.max-active-generations` | `1` | Concurrent Ollama generations |
| `queue.max-queued-generations` | `8` | Waiting generations before fallback |
| `conversation.timeout-seconds` | `45` | Idle session timeout |
| `conversation.max-distance` | `8.0` | Maximum talk distance |
| `conversation.player-cooldown-ms` | `1500` | Per-player generation cooldown |
| `conversation.bystanders-hear` | `false` | Whether nearby players hear replies |
| `conversation.delay-indicator-ms` | `1500` | Wait before showing the considering line |
| `conversation.delay-indicator-immediate-when-slow` | `true` | Show the considering line at once if the model is cold or the request is queued |
| `conversation.delay-followup-enabled` | `true` | Whether to send one still-thinking follow-up |
| `conversation.delay-followup-ms` | `15000` | Wait before the still-thinking follow-up |
| `delay-messages.considering` | `{name} is considering...` | Server-wide considering lines |
| `delay-messages.thinking` | `{name} is still thinking...` | Server-wide still-thinking lines |
| `delay-messages.fallback` | short timeout line | Server-wide timeout and error lines |
| `delay-messages.personalities.<name>` | unset | Optional per-personality delay lines |
| `follow.duration-seconds` | `8` | Maximum follow time |
| `follow.max-distance` | `10.0` | Maximum follow distance |
| `memory.database-file` | `memory.db` | Legacy SQLite filename; used when `database.sqlite.file` is unset |
| `memory.summarize-after-turns` | `16` | Turns collected before a conversation is summarized |
| `database.type` | `sqlite` | `sqlite` or `mysql` (`mariadb` is accepted as MySQL) |
| `database.table-prefix` | `cit2ai_` | Prefix for every cit2ai table, useful when the schema is shared |
| `database.sqlite.file` | `memory.db` | SQLite file inside the plugin folder |
| `database.mysql.host` | `127.0.0.1` | MySQL or MariaDB host |
| `database.mysql.port` | `3306` | MySQL or MariaDB port |
| `database.mysql.database` | `minecraft` | Database name |
| `database.mysql.user` | `cit2ai` | Database user |
| `database.mysql.password` | empty | Database password |
| `database.mysql.pool.maximum-size` | `10` | HikariCP maximum pool size |
| `database.mysql.pool.minimum-idle` | `1` | HikariCP minimum idle connections |
| `database.mysql.pool.connection-timeout-ms` | `10000` | Wait for a pooled connection |
| `database.mysql.pool.idle-timeout-ms` | `600000` | Idle connection timeout |
| `database.mysql.pool.max-lifetime-ms` | `1800000` | Maximum connection lifetime |
| `prompt-guard.enabled` | `true` | Validate and sanitize prompt text |
| `prompt-guard.max-persona-chars` | `8000` | Maximum personality file length |
| `prompt-guard.max-player-chars` | `500` | Maximum player chat length sent to the model |
| `prompt-guard.blocked-persona` | `fallback` | `fallback` uses a safe default persona; `silent` skips the reply |
| `prompt-guard.integrity.enabled` | `true` | Require personality files to match `.trusted.json` |
| `prompt-guard.integrity.mismatch-action` | `block` | `block` or `warn` when a trusted hash changes |
| `prompt-guard.output-filter.enabled` | `true` | Scan model replies before players see them |
| `prompt-guard.output-filter.action` | `replace` | `replace` with a safe line, or `redact` matching spans |
| `prompt-guard.url-allowlist` | empty | Host names allowed in personality or reply text, including subdomains |
| `prompt-guard.extra-deny` | empty | Extra regex rules (`pattern`, optional `id` and `action`) |
| `prompt-guard.extra-allow` | empty | Regexes that suppress a deny match |
| `prompt-guard.rules.*` | see defaults | Per-category action: `block`, `strip`, or `warn` |
| `defaults.allowed-actions` | all safe actions | Used when an NPC binding does not override actions |
| `fallback-lines` | short stall lines | Used when Ollama is busy or unreachable |
| `avatar.persist` | `true` | Save avatar pose and spawned flag in SQL |
| `avatar.restore-on-enable` | `true` | Respawn a saved spawned avatar when the plugin enables |
| `avatar.keep-loaded` | `true` | Keep a spawned persisted avatar's chunks loaded while idle |
| `avatar.idle-seconds` | `45` | Idle timeout used when `avatar.keep-loaded` is false |
| `avatar.chunk-ticket-radius` | `4` | Plugin chunk ticket radius around the avatar |
| `avatar.companion.catch-up-distance` | `18.0` | Companion teleports to catch up when farther than this |
| `avatar.follow.catch-up-distance` | companion value | Plain follow catch-up distance; defaults to the companion setting |
| `avatar.follow.stall-seconds` | `4` | Seconds without follow/companion progress before a path retry, then catch-up |
| `avatar.inventory.enabled` | `true` | Keep a persistent avatar inventory and equipment |
| `avatar.inventory.sneak-gives-stack` | `true` | Right-click gives one item; sneak-right-click gives the stack. When false, every give is one item |
| `avatar.inventory.give-range` | `8.0` | Maximum distance for giving items |
| `avatar.inventory.who-can-give` | `anyone` | `anyone`, `companion`, or `list` |
| `avatar.inventory.give-list` | empty | Player names allowed when `who-can-give` is `list` |
| `avatar.inventory.gui` | `true` | Open a read-only inventory view for players |
| `avatar.inventory.llm-intent` | `true` | If keywords miss, let the local model choose only a fixed inventory action |
| `companion.enabled` | `true` | Enable AI companions |
| `companion.personality` | `companion` | Personality file stem for companion chat |
| `companion.follow-distance` | `3.0` | Follow hold distance |
| `companion.catch-up-distance` | `18.0` | Teleport catch-up distance |
| `companion.max-per-player` | `1` | Companions allowed per player |
| `companion.logout` | `despawn` | `despawn` or `park` when the owner logs out |
| `companion.chat-radius` | `32.0` | How far nearby players can address a companion |
| `companion.nearby-players` | `true` | Whether players other than the owner may talk to a companion |
| `companion.ollama.base-url` | empty | Optional Ollama URL override; blank uses `ollama.base-url` |
| `companion.ollama.chat-model` | empty | Optional chat model override; blank uses `ollama.chat-model` |
| `companion.memory.enabled` | `true` | Persist per-player turns and retrieve episodic memories |
| `companion.memory.embed-model` | `nomic-embed-text` | Embedding model for companion memories |
| `companion.memory.top-k` | `5` | Memories injected into each reply |
| `companion.memory.max-memories` | `80` | Cap per companion and player |
| `companion.memory.idle-timeout-seconds` | `90` | Idle time before a session is reflected |
| `companion.memory.reflection-interval-seconds` | `300` | Minimum time between reflections for one pair |
| `companion.personality-traits.enabled` | `true` | Let traits drift from the personality-file starter |
| `companion.personality-traits.max-step` | `0.04` | Maximum trait change per reflection |

Example MySQL settings for a shared `minecraft` database:

```yaml
database:
  type: mysql
  table-prefix: "cit2ai_"
  mysql:
    host: "10.10.13.212"
    port: 3306
    database: "minecraft"
    user: "cit2ai"
    password: "change-me"
```

## Assistant avatar and camera

The avatar is a Citizens player-type NPC with the `cit2aiavatar` trait. It is separate from town conversation NPCs. Console commands such as `/cit2ai avatar spawn`, `walk`, `fly`, `tp`, `look`, `snap`, and `companion` are meant to be driven over SSH. A localhost REST API can do the same work when `avatar.rest.enabled` is true.

`snap` writes a PNG from the avatar eye using a server-side raycaster and also prints a BlueMap free-flight URL. `/cit2ai avatar follow <player>` walks after that player and uses the same catch-up teleport as companion mode when the target is farther than `avatar.follow.catch-up-distance` (the companion value when unset). Companion mode follows a chosen player across worlds, reports addressed chat and nearby hostiles as events, and keeps the same safety defaults: invulnerable, no building, no pickup, no economy. If follow or companion navigation stalls, the avatar retries the path once, then catches up, and records a `follow_stuck` event. Starting follow or companion for a new player replaces the previous target. Players can give items into the avatar's stored inventory and ask it to wear or hold them.

The avatar stays spawned when the companion player logs out and after a restart. Restore uses the saved name, location, skin, companion target, and inventory. If the companion is offline, the avatar idles in place and resumes following when that player returns. Players address it with `/ask` or by name in chat. Phrases such as `wear this helmet`, `hold the sword`, `what are you carrying?`, and `give me back the bread` are handled as inventory actions. Contents stay stored if the avatar despawns; they are not dropped on the ground.

`avatar.keep-loaded` defaults to `true`. While the avatar is meant to stay spawned, the plugin keeps its chunk tickets and Citizens `KEEP_CHUNK_LOADED` so an idle chunk unload cannot despawn it. If it still despawns, the next tick respawns it at the stored location. Set `avatar.keep-loaded` to `false` to release tickets after `avatar.idle-seconds` as before.

`avatar.skin` defaults to `none`, which keeps a fixed skin independent of the NPC name. A player name such as `HammerHedd` fetches that account's signed Mojang profile skin and caches the texture in avatar state. `avatar.ask-radius` defaults to `32.0`; the companion target can address the avatar from anywhere.

Full setup, command, REST, camera, and verification notes are in [docs/avatar-camera.md](docs/avatar-camera.md).

## AI companion

A companion is a player-owned Citizens NPC with the `cit2aicompanion` trait. It follows its owner with the same follow stance, stall recovery, and catch-up teleport as the avatar, including across worlds. Addressed chat is answered by Ollama with the companion personality file, `plugins/cit2ai/personalities/companion.md` by default. That file stays the starter character and is always the prompt anchor. Recent turns, episodic memories, relationship notes, and slowly drifting traits are stored per companion and player and layered on top of the file. Editing the file still changes the base character and re-derives the starter traits. A memory and trait reset returns the companion to that file-defined starter. Inventory and equipment reuse the avatar inventory service. Commands, persistence, and config are in [docs/companion.md](docs/companion.md).

## Other plugins

```java
AiBrainProvider brain = Bukkit.getServicesManager().load(AiBrainProvider.class);
MemoryStore memory = Bukkit.getServicesManager().load(MemoryStore.class);
```
