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

`cit2ai.companion.use` defaults to true. `cit2ai.companion.admin` defaults to op.

## Talking

Address the companion by name, for example `Companion, what is over that ridge?` or `@Companion`. Talking requires `cit2ai.companion.use`. The owner can speak from anywhere. Other players must be within `companion.chat-radius` when `companion.nearby-players` is true. If a message also addresses the assistant avatar, the avatar handles it. Inventory phrases such as `wear this helmet` use the same keyword and model-intent handling as the avatar.

Replies come from Ollama `/api/chat` using `companion.md` (or the configured personality file) and a short per-companion history. Calls run off the main thread. If Ollama is down or the generation queue is full, the companion speaks `companion.fallback-line`.

## Persistence

Companion id, owner UUID, NPC id, name, pose, spawned flag, and parked flag are stored in `cit2ai_companion_state`. Inventory and equipment bytes are stored in `cit2ai_companion_inventory`. The table prefix from `database.table-prefix` is honored for SQLite and MySQL. `companion.max-per-player` can keep more than one companion for the same owner.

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
```

Blank `companion.ollama` values use `ollama.base-url` and `ollama.chat-model`. `companion.model` and `companion.endpoint` are accepted as aliases.
