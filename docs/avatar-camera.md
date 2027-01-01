# Assistant avatar and camera

The cit2ai avatar is a Citizens player-type NPC that an external assistant can move around the server and use as a camera. It does not need a Mojang account. The Minecraft server stays in online mode with the whitelist enabled.

Town guide NPCs keep the `cit2ai` trait. The avatar uses a separate `cit2aiavatar` trait. Chat with town NPCs cannot spawn, move, or command the avatar.

## Setup

1. Build the plugin with `./gradlew build` and copy `build/libs/cit2ai-1.0.0.jar` into `plugins/` with Citizens already installed.
2. Start the Paper server once so `plugins/cit2ai/config.yml` is written.
3. Leave `avatar.rest.enabled` false unless the assistant will call the localhost API. If you enable it, set `avatar.rest.token` to a secret of at least 16 characters and keep `avatar.rest.bind` at `127.0.0.1`.
4. Optional: set `camera.bluemap.base-url` to the BlueMap site, for example `http://127.0.0.1:8100`.
5. Optional: set `camera.vanilla-jar` if the plugin cannot find a jar that contains `assets/minecraft/textures/block/stone.png`. When textures are missing, snapshots still render with block colors, shading, fog, sky, water, and transparency.

WorldGuard is optional. When it is installed, the avatar refuses destinations that deny entry and stops if it walks into a denied region.

## Console commands

Console and operators with `cit2ai.admin.avatar` can run:

| Command | Purpose |
| --- | --- |
| `/cit2ai avatar spawn [world] <x> <y> <z> [name]` | Spawn or move the avatar. A player can omit coordinates to spawn at their feet. |
| `/cit2ai avatar despawn` | Despawn the avatar and release chunk tickets. |
| `/cit2ai avatar where` | Print world, eye position, yaw, pitch, and the current follow or companion target. |
| `/cit2ai avatar walk [world] <x> <y> <z>` | Walk with the Citizens navigator. Returns a job id. |
| `/cit2ai avatar fly [world] <x> <y> <z>` | Fly with the Citizens flying navigator. Returns a job id. |
| `/cit2ai avatar tp [world] <x> <y> <z> [yaw] [pitch]` | Load the destination chunk, then teleport or respawn. Works across worlds. |
| `/cit2ai avatar look <x> <y> <z>` | Look at a point. |
| `/cit2ai avatar look <yaw> <pitch>` | Set yaw and pitch. |
| `/cit2ai avatar follow <player>` | Follow a player until `stop`. Catch up when farther than `avatar.follow.catch-up-distance`. |
| `/cit2ai avatar companion <player>` | Adventure with that player: keep pace, stay behind, catch up across worlds. |
| `/cit2ai avatar companion off` | Leave companion mode. |
| `/cit2ai avatar say <message>` | Speak in public chat near the avatar, labeled with the spawned NPC name. |
| `/cit2ai avatar tell <player> <message>` | Speak privately to one player, labeled with the spawned NPC name. |
| `/cit2ai avatar snap` | Render a PNG from the avatar eye. |
| `/cit2ai avatar snap <world> <x> <y> <z> <yaw> <pitch>` | Render from an explicit camera pose. |
| `/cit2ai avatar stop` | Cancel the current walk, fly, follow, or companion job. |
| `/cit2ai avatar job [id]` | Show job state: running, arrived, blocked, timed out, or cancelled. |
| `/cit2ai avatar events [afterId]` | Drain assistant events after an id. |
| `/cit2ai avatar abilities` | Show whether later fight/carry abilities are enabled. |
| `/cit2ai avatar reload` | Despawn and respawn from saved state, applying current config name, skin, and companion settings. Location and companion target stay the same. Also available as `/cit2ai reload avatar`. |
| `/cit2ai avatar rename <name>` | Change the NPC name and persist it. The skin stays independent of the name. |
| `/cit2ai avatar skin <player\|clear>` | Borrow a signed Mojang profile skin by player name, or `clear` to keep the fixed default. |

Players can also use:

| Command | Purpose |
| --- | --- |
| `/cit2ai avatar give` | Give the held item. Right-click the avatar while holding an item to do the same. Sneak-right-click gives the whole stack when `avatar.inventory.sneak-gives-stack` is true. |
| `/cit2ai avatar take <item\|slot\|all>` | Return items to the player. Companion players and holders of `cit2ai.avatar.take` may do this. |
| `/cit2ai avatar inventory` | Show a text list. Players can open a read-only GUI when `avatar.inventory.gui` is true. |
| `/cit2ai avatar equip <item name\|slot> [hand\|offhand\|head\|chest\|legs\|feet]` | Move an inventory item onto the Citizens `Equipment` trait. Armor slots are chosen from the item type when omitted. |
| `/cit2ai avatar unequip <slot>` | Move equipment back into inventory. |

Walk and fly stay in the current world. Use `tp` to change worlds. Long moves return a job id immediately. Poll `job` until the state is `arrived`, `blocked`, or `timed_out`.

With `avatar.keep-loaded` true (the default), a spawned persisted avatar keeps plugin chunk tickets around itself even while idle, and Citizens `KEEP_CHUNK_LOADED` stays on. Tickets are released on explicit despawn or plugin disable. Set `avatar.keep-loaded` to false to restore the old rule: tickets are held only while the avatar is active and released when it is idle or despawned. Destination chunks are loaded with `getChunkAtAsync(..., false)` so the camera never generates new terrain.

## Follow and companion mode

`follow` walks after the chosen player until `stop`. It uses `avatar.companion.spacing` as the hold distance and teleports to catch up when farther than `avatar.follow.catch-up-distance`. If that key is omitted, follow uses `avatar.companion.catch-up-distance`. Catch-up loads the destination chunk and stands near the player with the same safe-spot logic companion mode uses.

`companion` is the in-game adventure mode. Unlike town-NPC follow, it has no 8-second or 10-block cap. The avatar:

- walks behind the chosen player at `avatar.companion.spacing`
- holds still and looks at the player while the gap stays between `spacing` and about `spacing + 2`, with hysteresis so it does not shuffle in and out of that band
- steps back to the stand-behind point once when closer than `spacing`
- matches pace, including sprint
- teleports to catch up when farther than `avatar.companion.catch-up-distance` or when the player changes world or uses a portal
- steps aside in doorways so it does not block the player
- stays invulnerable and still cannot break, place, pick up ground items, or use economy
- can receive items into a stored inventory and wear or hold them when asked

Both `follow` and `companion` watch for a stalled navigator. If the avatar makes no meaningful progress toward the target for `avatar.follow.stall-seconds` (default 4), or the path fails while still far away, it retries once with a fresh path and then catch-up teleports. That recovery logs one console line and publishes a `follow_stuck` event. Starting follow or companion for another player cancels the previous job, clears stance and navigation, and `where` / `job` report the new target.

Players talk to the avatar with `/ask <message>` or by addressing it in normal chat, for example `Minecraft, what is that statue?` or `@Minecraft`. Name matching is case-insensitive. Addressed chat works whether companion mode is on or off. The companion target can address the avatar from anywhere; other players must be within `avatar.ask-radius`. Inventory phrases such as `Minecraft, wear this helmet` are matched first with fixed keywords. If the text looks like an inventory request but the keywords miss, the local model may choose only `inventory`, `give`, `take`, `equip`, `unequip`, or `none`, with validated arguments. PromptGuard still sanitizes the player text. Other addressed messages are stored as `player_chat` events for the external assistant. `/say` is a server broadcast command and is not captured. The plugin does not send town-NPC Ollama traffic for ordinary avatar chat.

Assistant events, polled with `/cit2ai avatar events` or `GET /v1/avatar/events?after=`:

- `player_chat` — a player addressed the avatar
- `companion_start` / `companion_stop`
- `companion_location` — companion player moved, at a low rate
- `companion_world` — companion player changed world
- `companion_catch_up` — avatar teleported to catch up
- `follow_stuck` — follow or companion navigation stalled and the avatar caught up
- `nearby_hostile` — hostile mobs near the companion player, scanned every `hostile-scan-ticks`
- `avatar_say` — the avatar spoke
- `item_received` — a player gave an item
- `item_returned` — an item was returned to a player
- `equipped` — the avatar wore or held an item
- `unequipped` — equipment returned to inventory

## Camera

`snap` renders a PNG with a server-side software raycaster:

1. Load generated chunks asynchronously without generating new ones.
2. Capture Paper `ChunkSnapshot`s on the main thread.
3. Raytrace off the main thread.

The first renderer uses block colors, face shading, distance fog, sky, water, and basic transparency. If a vanilla or Paper jar with block textures is found, those textures are sampled as well. Set `camera.textures` to `off` to force colors, or `on` to warn when textures are missing.

Default output is 1280x720. Files go to `plugins/cit2ai/snapshots/` with world, coordinates, and UTC time in the name, plus a JSON sidecar. Old files are removed by `camera.keep-count` and `camera.keep-hours`.

Each snapshot also reports a BlueMap free-flight URL:

```text
#<map>:<x>:<y>:<z>:0:<rotation>:<angle>:0:0:free
```

`rotation` is yaw plus pi, normalized. `angle` is pi/2 minus pitch, both in radians. If `camera.bluemap.base-url` is set, the plugin prefixes that URL.

## Local REST API

The REST API is disabled by default. When enabled it binds only to loopback and requires `Authorization: Bearer <token>`.

```bash
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8765/v1/avatar/where
curl -s -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"world":"world","x":120,"y":70,"z":-40}' \
  http://127.0.0.1:8765/v1/avatar/walk
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8765/v1/avatar/jobs/JOBID
curl -s -H "Authorization: Bearer $TOKEN" -X POST http://127.0.0.1:8765/v1/avatar/snap
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8765/v1/avatar/events?after=0
curl -s -H "Authorization: Bearer $TOKEN" -o snap.png \
  http://127.0.0.1:8765/v1/avatar/snapshots/FILE.png
```

POST paths match the console actions: `/spawn`, `/despawn`, `/walk`, `/fly`, `/tp`, `/look`, `/follow`, `/companion`, `/say`, `/tell`, `/snap`, `/stop`.

## Safety defaults

- The avatar is not an operator.
- Citizens protection and invulnerability stay on.
- Block break, block place, ground-item pickup, opening the avatar's own inventory, and payments are blocked.
- Avatar inventory contents are stored in SQL and restored after restart, reload, or unexpected despawn. Despawn does not drop those items.
- WorldGuard entry is respected when WorldGuard is present.
- Town NPC chat and town NPC actions cannot control the avatar.
- Later abilities `avatar.abilities.fight` and `avatar.abilities.carry` default to false and also require `cit2ai.avatar.ability.fight` or `cit2ai.avatar.ability.carry`. Combat stays unused. Inventory carrying is available through the stored avatar inventory.
- `/cit2ai avatar abilities` reports fight, carry, and inventory.

## Persistence

Avatar UUID, name, pose, flying flag, spawned flag, companion target, and skin are stored in SQL table `cit2ai_avatar_state` (prefix configurable). Inventory and equipment bytes are stored in `cit2ai_avatar_inventory`. SQLite is the default. MySQL uses the same tables. Items are serialized with Paper `ItemStack#serializeAsBytes` so custom names, enchantments, and PDC survive. On enable, a spawned avatar is restored if `avatar.restore-on-enable` is true, using the saved name, location, skin, and companion target. `avatar.name` is only the default when spawn omits a name. Say, tell, and `avatar_say` events use the spawned name stored with that state.

The avatar stays in the world when the companion player logs out and across server restarts. If the companion target is offline, the avatar idles in place. With `avatar.keep-loaded` true, it keeps chunk tickets while idle so a chunk unload cannot silently despawn it. If Citizens still despawns it, the next tick loads the stored chunk and respawns it. When that player logs back in, companion follow resumes automatically.

`/cit2ai avatar reload` (or `/cit2ai reload avatar`) despawns and respawns the avatar from saved state and applies the current config name, skin, and companion settings without a server restart. Location and companion target are kept. Use this after changing `avatar.name` or `avatar.skin` if a restart restored a stale name such as `Guide`.

## Skin

`avatar.skin` defaults to `none` (blank is the same). That keeps a fixed default skin that does not follow the NPC name. Citizens player NPCs otherwise fetch the Mojang skin for the NPC name, so renaming `Guide` to `Minecraft` would change the skin.

Set `avatar.skin` to a player name to borrow that account's signed Mojang profile skin. The plugin looks up the profile by name through the Mojang API. It does not copy the live player's current skin, so another plugin that changes an online player's appearance cannot change the avatar. The texture value and signature are cached in avatar state so the skin survives restarts and Mojang API outages.

A texture value and signature can be set instead:

```yaml
avatar:
  skin:
    texture: "<base64 value>"
    signature: "<base64 signature>"
```

`/cit2ai avatar skin <player>` changes the skin live and persists it. `/cit2ai avatar skin clear` returns to the fixed default. Renaming never changes the skin because Citizens `SkinTrait` default-skin fetching stays disabled.

## Verification

On the Paper console:

```text
cit2ai avatar spawn world 0 80 0 Guide
cit2ai avatar where
cit2ai avatar look 0 -20
cit2ai avatar snap
cit2ai avatar walk world 16 80 0
cit2ai avatar job
cit2ai avatar companion <yourName>
cit2ai avatar say I can see the market from here.
cit2ai avatar tell <yourName> Checking the statue north of the market.
cit2ai avatar events
cit2ai avatar companion off
cit2ai avatar reload
cit2ai avatar skin clear
cit2ai avatar despawn
```

Confirm the PNG and JSON appear under `plugins/cit2ai/snapshots/`, a persisted avatar stays spawned with no players online when `avatar.keep-loaded` is true, a non-op player cannot run avatar control commands such as `/cit2ai avatar spawn`, and a nearby player can give, inspect, and take inventory items with the inventory commands.

## Planned follow-up

This version delivers the avatar, camera, REST/console control, companion follow, addressed chat, assistant events, and a stored inventory with equipment. Later work can add:

- optional combat alongside the companion player, still gated by config and permission
- richer entity snapshots in the camera, beyond blocks
- a push channel for events instead of polling
