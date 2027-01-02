# AI companion

The companion is a second Citizens player-type NPC, separate from the externally driven assistant avatar. Each companion belongs to one player, follows that owner with the same follow, stall recovery, and catch-up teleport used by the avatar, and answers addressed chat through the local Ollama chat model. The assistant avatar is unchanged and is still driven by console, REST, or the external helper.

## Commands

| Command | Permission | Purpose |
| --- | --- | --- |
| `/cit2ai companion summon [name]` | `cit2ai.companion.use` | Spawn a companion beside you and start following, up to `companion.max-per-player`. |
| `/cit2ai companion dismiss` | `cit2ai.companion.use` | Despawn and forget your companions. |
| `/cit2ai companion rename <name>` | `cit2ai.companion.use` | Change the nearest companion name used in chat. Names must be 3 to 16 characters and cannot match the assistant avatar. |
| `/cit2ai companion list` | `cit2ai.companion.admin` | List persisted companions. |
| `/cit2ai companion give` | `cit2ai.companion.use` | Give the held item to your companion. Right-clicking a companion while holding an item gives to that companion. |
| `/cit2ai companion take <item\|slot\|all>` | owner, or `cit2ai.companion.take` | Return items from your companion inventory. |
| `/cit2ai companion inventory` | owner | List your companion inventory, or open a read-only view. |
| `/cit2ai companion equip <item name\|slot> [hand\|offhand\|head\|chest\|legs\|feet]` | owner | Wear or hold an item from your companion inventory. |
| `/cit2ai companion unequip <slot>` | owner | Return worn or held equipment to your companion inventory. |
| `/cit2ai companion memory [player]` | owner, or `cit2ai.companion.admin` | Show starter personality, traits, relationship, and top memories for you or another player. Admins inspect the nearest companion. |
| `/cit2ai companion forget <player\|all>` | owner, or `cit2ai.companion.admin` | Clear memory for one player or every player on the nearest owned companion, or the nearest companion for an admin. Run the same command again with `confirm`. |
| `/cit2ai companion traits` | owner | Show current traits and the generated manner. |
| `/cit2ai companion reset` | `cit2ai.companion.admin` | Clear memories and restore traits from the current personality file. Asks for `confirm`. |

`cit2ai.companion.use` defaults to true. `cit2ai.companion.admin` defaults to op.

## Talking

Address the companion by name, for example `Companion, what is over that ridge?` or `@Companion`. Talking requires `cit2ai.companion.use`. The owner can speak from anywhere. Other players must be within `companion.chat-radius` when `companion.nearby-players` is true. If a message also addresses the assistant avatar, the avatar handles it. Inventory phrases such as `wear this helmet` use the same keyword and model-intent handling as the avatar.

Replies come from Ollama `/api/chat`. The personality file is loaded the same way as other cit2ai personas: `companion.md` by default, or the file named by `companion.personality`. That file is always included as the starter character. Initial trait values are derived from the file text, or from optional `traits:` front matter. Evolved traits, a short self-description, the relationship with the speaking player, retrieved memories, and recent turns are layered on top of the file. They do not replace it. Editing the file and running `/cit2ai reload` changes the base character immediately and derives the starter traits again from the current file. Memories stay until a reset.

Each companion keeps memory per player. The owner is the usual case, and nearby players who talk to the companion get their own history, memories, and relationship profile. Recent turns survive restarts. After an exchange, a small JSON extraction call stores notable facts, events, preferences, and in-jokes with `nomic-embed-text` embeddings from Ollama `/api/embed`. Retrieval scores cosine similarity together with recency and importance. Near-duplicate memories are merged, and each pair is capped.

Reflection runs after owner logout, dismiss, or idle timeout, and again on a rate limit. It rewrites the relationship profile, applies small clamped trait deltas, and consolidates memories. Calls stay off the main thread. If Ollama is down, work is queued in SQL and retried later.

`/cit2ai companion reset` returns the companion to the current personality file: memories and relationship notes are cleared, and traits are derived again from that file.

Calls run off the main thread. If Ollama is down or the generation queue is full, the companion speaks `companion.fallback-line`.

## Persistence

Companion id, owner UUID, NPC id, name, pose, spawned flag, and parked flag are stored in `cit2ai_companion_state`. Inventory and equipment bytes are stored in `cit2ai_companion_inventory`. Recent turns, episodic memories, relationship profiles, personality traits, and retry jobs use `cit2ai_companion_turns`, `cit2ai_companion_episodes`, `cit2ai_companion_relationships`, `cit2ai_companion_personality`, and `cit2ai_companion_mind_jobs`. Embeddings are stored as float32 blobs. The table prefix from `database.table-prefix` is honored for SQLite and MySQL. Existing installs gain the new tables on startup. `companion.max-per-player` can keep more than one companion for the same owner.

On owner logout the default `companion.logout: despawn` hides the companion and respawns it beside the owner on login. `park` leaves the companion in the world until the owner returns.

## Config

```yaml
companion:
  enabled: true
  name: "Companion"
  personality: companion
  follow-distance: 3.0
  catch-up-distance: 18.0
  max-per-player: 1
  logout: despawn
  chat-radius: 32.0
  nearby-players: true
  max-history-turns: 8
  fallback-line: "The trail went quiet for a moment. Ask me again."
  ollama:
    base-url: ""
    chat-model: ""
  memory:
    enabled: true
    embed-model: nomic-embed-text
    top-k: 5
    max-memories: 80
    idle-timeout-seconds: 90
    reflection-interval-seconds: 300
  personality-traits:
    enabled: true
    max-step: 0.04
    traits: [boldness, playfulness, warmth, curiosity, formality]
```

Blank `companion.ollama` values use `ollama.base-url` and `ollama.chat-model`. `companion.model` and `companion.endpoint` are accepted as aliases. Blank `companion.memory` endpoints use the companion or plugin Ollama settings. `companion.personality` can stay a file stem, or become a map with `file:` plus the trait keys.
