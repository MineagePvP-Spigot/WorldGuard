# WorldGuard 6.2 Mineage backport 1.0.0

This build targets Minecraft 1.8.8. It uses the WorldGuard 6.2 release source at EngineHub commit `8e35db0f35c5203474a0b7caf60e751310548e4c`, the WorldGuard 6 API, and the existing WorldGuard region data format. Bukkit reports the version as `6.2;Mineage-1.0.0`. WorldGuard's upstream license and source notices are included.

## Flags

Run `/rg flags <region>` to see all registered flags, including unset ones. Use `-p <page>` to change pages. The `/rg flag <region> <flag> <value>` command uses the same registry for tab completion. Omit the value to remove a flag. For state flags, `none` clears the state and retains any existing group selection.

| Flag | Effect when configured |
| --- | --- |
| `block-trampling` | Controls farmland trampling. The existing world-wide trampling rules take precedence. |
| `crop-growth` | Controls growth events for wheat, carrots, potatoes, nether wart, cocoa, sugar cane, cactus, melon and pumpkin. |
| `item-frame-rotation` | Controls rotating an item in a filled frame. |
| `natural-health-regen` | Controls natural player regeneration. |
| `natural-hunger-drain` | Controls player food-level decreases. |
| `nonplayer-protection-domains` | A shared domain associates non-player causes with configured regions across boundaries. |
| `snowman-trails` | Controls snow golem trails. The existing world-wide option takes precedence. |
| `teleport-message` | Sends a message after a successful `/rg tp`. |
| `use-anvil` | Controls anvil usage. An unset flag falls back to the legacy interaction rules. |
| `wither-damage` | Controls the wither's own explosion. Existing wither-skull rules still apply to projectiles. |

## Optional config settings

Set these keys in the main WorldGuard config for all worlds, or in an individual WorldGuard world config. Each setting below shows its default.

| Key | Default | Effect |
| --- | --- | --- |
| `event-handling.break-hoppers-on-denied-move` | `true` | Uses the legacy break-and-cancel response. Set to `false` for cancel-only. |
| `event-handling.improve-hopper-minecart-checks` | `false` | Uses container access checks for relevant hopper-minecart interactions. |
| `mobs.apply-mob-damage-to-potions` | `false` | Applies mob-damage rules to harmful mob-thrown splash potions affecting players. |
| `mobs.block-armor-stand-destroy` | `false` | Protects armor stands from direct and projectile damage from mobs. |
| `mobs.block-vehicle-entry` | `false` | Prevents mobs from entering vehicles. |
| `protection.use-max-priority-association` | `false` | Limits the source regions used for non-player association to the highest priority. |
| `regions.disable-bypass-cache` | `false` | Checks bypass permissions without the short session cache. |
| `regions.disable-bypass-on-login` | `false` | Starts affected worlds with ordinary protection for staff until they enable their bypass. |
| `regions.protect-dispenser-boundaries` | `false` | Checks destinations for relevant dispenser actions, such as buckets and ignition. |
| `regions.protect-mount-boundaries` | `false` | Checks entry and exit when mounting a known entity across a region boundary. Ordinary movement checks cover dismount movement. |
| `regions.protect-piston-boundaries` | `false` | Checks relevant piston sources in addition to destinations. |
| `regions.protect-vehicles-from-fishing` | `false` | Checks vehicle protection before reeling in a caught vehicle. |
| `regions.set-parent-on-claim` | Empty | Sets the named world region as the parent of new player claims. |

Other changes include `/rg list -i <search>`, `/rg list -s` for the WorldEdit selection, spectator center teleport with `/rg tp -c`, and `/rg toggle-bypass [on|off]` for staff who already have bypass permission. The build also fixes healing registration, session state, parent-child links, several legacy event handlers, and overlapping region saves.

The server's 1.8.8 event API determines which backports fit. Complete `lava-harden` and `moisture-change` coverage would require changes to the server implementation.

WineSpigot skips WorldGuard when delivering native bucket dispenser events if `events.disable-unnecessary-worldguard-events` is enabled. To use dispenser boundary protection for water and lava buckets on WineSpigot, set that key to `false` in `wine.yml` and restart. WineSpigot will then deliver other WorldGuard events it also skips with the optimization enabled.

TacoSpigot and WineSpigot need `hopper.fire-InventoryMoveItemEvent: true` in the applicable world settings of `taco.yml` for native hopper and hopper-minecart checks. WorldGuard reports these dependencies when the options are enabled. The server's configuration controls event delivery.

## Hardening update

- Keep pending region edits after a failed save. Reject malformed region files before replacing the loaded regions, preserve unreadable custom flag values, and keep previous YAML when serialization fails.
- Check permissions for each region before forced removal and confirm the approved tree still matches at removal time. Bound the bypass permission cache lifetime even during frequent checks.
- Apply movement effects after accepted moves and handle same-coordinate world changes. Preserve the actual prior game mode and enforce the active mode, honor the configured teleport exit, and validate health and hunger bounds.
- Fix optional dispenser and hopper-minecart checks. Resolve the flying-collision cause once, skip unrelated damage queries, and reuse region queries and TNT classification within each event.
- Validate replacement regions before `/wg reload` switches to them. If a region file fails to load, the command identifies the error and the active protections stay in effect.
- Preserve edits made during background saves, reject duplicate YAML keys before they can overwrite stored data, and retain the persistent ancestor of a region with a temporary parent.
- Confirm movement and mounts before applying boundary effects. Check permission on each child that `/rg remove -u` would unlink. Allow vanilla bucket ejection toward cobwebs with dispenser boundary protection enabled.

## Region storage and commands

- `/rg border` toggles a private particle preview with the `worldguard.region.border` permission. It follows the highest-priority cuboid or polygon containing the player. At equal priority a child takes precedence over its ancestor, then the first remaining region ID in alphabetical order is shown. The preview pauses outside physical regions.
- Set `regions.border-preview.particle` in `config.yml` to a native 1.8.8 particle name. The default is `REDSTONE`. Block and item particles use a stone texture by default. Toggle messages use `region.border.enabled` and `region.border.disabled` in `lang.yml`. `/wg reload` applies these settings.
- `/rg load` and `/rg save` accept a world by name or with `-w <world>`. Without a world, a player targets their current world and the console targets all loaded worlds. An invalid world name reports an error.
- Startup and reload reject existing blank or malformed region files. Use `regions: {}` to clear a world's saved regions intentionally. A new world can start without a region file. After repairing a file, use `/rg load -w <world>` to load it.
- Global `config.yml` requires a YAML mapping. Use `{}` to use defaults. An empty per-world configuration inherits global settings. Duplicate settings and invalid types at known settings are reported during load.
- If the same world's file and in-game regions were both edited, WorldGuard reports a conflict and keeps both versions available. Reconcile the entries before saving or reloading that world.
- Changing the active storage backend or its connection settings requires a full restart. Region migrations report failures by world. Add-ons should get the current region manager again before writing after a world reload.
- Staff edits refresh active sessions. Chunk lookups include polygon boundaries, and piston, hopper, and farmland decisions use the current rules.

## Rebuild

Run `bash build-legacy.sh` with a Java 8 `JAVA_HOME` and the listed dependencies. The script verifies the official WorldGuard 6.2 base JAR, compiles the legacy source, and reuses the original shaded libraries. For a full release build, set `COMMAND_BOOK_JAR=/path/to/commandbook-2.3.jar` to compile the localized CommandBook integration and corrected god-mode adapter against [CommandBook 2.3](https://maven.enginehub.org/repo/com/sk89q/commandbook/2.3/commandbook-2.3.jar). The source archive includes upstream license and copyright notices.

See [audit-tests](audit-tests/README.md) to run the Java 8 regression suite against the packaged JAR.
