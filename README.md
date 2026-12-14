# WorldGuard

Region protection and world rules for Minecraft 1.8.8.

## Supports

- Spigot 1.8.8 and compatible server forks.
- WorldEdit 6 supplies selections used to define and edit regions.

## Features

- Protect cuboid and polygon regions using owners, members, priorities, and parent regions.
- Configure PvP, explosions, mob damage, interactions, and other behavior with region flags.
- Inspect registered flags and their values with `/rg flags`.
- Preview the current region with `/rg border`. The outline is visible only to you and follows the highest-priority region as you move. A child takes precedence over its parent at equal priority.
- Configure world-wide protections and item and block blacklist rules.

See [MINEAGE-BACKPORT.md](MINEAGE-BACKPORT.md) for the added flags and optional protection settings.

## Installation and configuration

Download the JAR from [Releases](https://github.com/MineagePvP-Spigot/WorldGuard/releases). Keep `plugins/WorldGuard/` when upgrading so your settings and saved regions are carried forward.

WorldGuard generates `plugins/WorldGuard/lang.yml`. Edit its UTF-8 values to change messages, using `&` color codes and keeping the placeholders you want to display. `Prefix` adds a single separating space to regular messages. Edit command syntax under `command-usage:`. Region-specific messages take precedence over language defaults. Set `regions.border-preview.particle` in `config.yml` to change the outline particle. The default is `REDSTONE`. Run `/wg reload` to apply changes.

## Commands

`/rg`, `/region`, and `/regions` are aliases. `/wg` is short for `/worldguard`. Brackets indicate optional arguments.

| Command | Description |
| --- | --- |
| `/rg define <id> [owners]` | Create a region from the current WorldEdit selection. |
| `/rg redefine <id>` | Replace the shape of a region with the current selection. |
| `/rg claim <id>` | Claim your selection as a region, subject to the configured claim limits. |
| `/rg select <id>` | Load a region as a WorldEdit selection. |
| `/rg info [id]` | Show a region's bounds, owners, members, and other settings. Omit the ID to inspect your location. |
| `/rg list [page]` | List regions. Use `-i <text>` to filter IDs or `-s` to search within your WorldEdit selection. |
| `/rg flags [id]` | Show registered flags and their current values. Use `-p <page>` to change pages. |
| `/rg flag <id> <flag> [value]` | Set a flag. Omit the value to remove it. |
| `/rg setpriority <id> <priority>` | Set a region's priority. |
| `/rg setparent <id> [parent]` | Set or clear the region's parent. |
| `/rg addmember <id> <members>` / `/rg removemember <id> <members>` | Grant or remove region membership. |
| `/rg addowner <id> <owners>` / `/rg removeowner <id> <owners>` | Grant or remove region ownership. |
| `/rg remove <id>` | Remove a region. Child regions require unlinking or explicit removal. |
| `/rg teleport <id>` | Teleport to a region's configured point. `-s` targets the region spawn point and `-c` targets its center in spectator mode when permitted. |
| `/rg border` | Toggle the private particle outline for your current region. |
| `/rg toggle-bypass [on/off]` | Toggle your existing region bypass in the current world. |
| `/rg load [world]` / `/rg save [world]` | Reload or save region data. You can also name a world with `-w <world>`. |
| `/rg migratedb <from> <to>` / `/rg migrateuuid` | Migrate region storage or convert stored player names to UUIDs. |
| `/wg version` / `/wg reload` | Show the version or reload WorldGuard configuration and region data. |
| `/wg report` | Write a WorldGuard diagnostic report. |
| `/wg profile <minutes>` / `/wg stopprofile` | Start or stop a server profile. |
| `/wg running` / `/wg flushstates [player]` | List queued tasks or reset WorldGuard session state for one player or everyone. |
| `/wg debug <testbreak/testplace/testinteract/testdamage> <player>` | Test an event from a player's point of view for protection diagnostics. |
| `/stopfire [world]` / `/allowfire [world]` | Pause or restore fire spread in a world. |
| `/halt-activity [-c] [-i]` | Halt intensive server activity. Use `-c` to resume activity or `-i` to check its status. |
| `/god [player]` / `/ungod [player]` | Enable or disable invulnerability. |
| `/heal [player]` / `/slay [player]` | Heal or kill a player. |
| `/locate [player]` | Set your compass to a player or restore its default target. |
| `/stack` | Combine matching items in your inventory. |

## Permissions

Operators receive WorldGuard permissions by default while `op-permissions` is enabled. Region-scoped actions use `worldguard.region.<action>.<id>` for other regions, `worldguard.region.<action>.member.<id>` for members and owners, or `worldguard.region.<action>.own.<id>` for owners. Replace `<id>` with the lowercase region ID.

| Permission | Description |
| --- | --- |
| `worldguard.region.define`, `worldguard.region.claim` | Define an administrative region or claim a selection as a player. |
| `worldguard.region.unlimited` | Ignore ordinary claim size and ownership limits where those limits apply. |
| `worldguard.region.<action>.<id>` | Allow a region-scoped `redefine`, `select`, `info`, `setpriority`, `setparent`, `addmember`, `removemember`, `addowner`, `removeowner`, or `remove` action. Ownership and membership select the corresponding form above. |
| `worldguard.region.list`, `worldguard.region.list.own` | List all regions or list your own regions. |
| `worldguard.region.flag.regions.<id>`, `worldguard.region.flag.flags.<flag>.<id>` | Choose which regions and flags a player may edit. WorldGuard also supports flag-value restrictions. |
| `worldguard.region.teleport.<id>`, `worldguard.region.teleportcenter.<id>` | Teleport to a region's configured point or center. These use the same ownership and membership forms. |
| `worldguard.region.border` | Show the particle outline for your current region. |
| `worldguard.region.bypass.<world>`, `worldguard.region.toggle-bypass` | Bypass protection in a world and control whether that existing bypass is active. Toggling requires both. |
| `worldguard.region.load`, `worldguard.region.save` | Load or save region data. |
| `worldguard.region.migratedb`, `worldguard.region.migrateuuid` | Migrate the region database or stored player identifiers. |
| `worldguard.reload`, `worldguard.report`, `worldguard.profile` | Reload settings, generate reports, or manage profiling. |
| `worldguard.running`, `worldguard.flushstates`, `worldguard.debug.event` | Inspect running tasks, reset state, or test a protection event. |
| `worldguard.fire-toggle.stop`, `worldguard.halt-activity` | Control fire spread or the emergency halt. |
| `worldguard.god`, `worldguard.heal`, `worldguard.slay` | Run the corresponding command on yourself. Each command has an `.other` permission for targeting another player. |
| `worldguard.locate`, `worldguard.stack` | Use the compass locator or stack items. |
| `worldguard.notify` | Receive WorldGuard staff notifications. |

## Placeholders

WorldGuard substitutes these tokens in its language and region messages.

| Placeholder | Where to use it | Description |
| --- | --- | --- |
| `%1%`, `%2%`, and higher numbered tokens | `lang.yml` | Values supplied by the specific message, in order. For example, `region-info.basics` uses the region ID, type, and priority. |
| `%usage%` | `IncorrectUsage` in `lang.yml` | The command syntax for the attempted command. |
| `%name%`, `%world%`, `%health%`, `%online%` | Region greeting, farewell, and teleport messages | The player's display name, current world, current health, and online player count. |
| `%id%` | Region messages | The account name in greeting and farewell messages. In a teleport message, it is the destination region ID. |

## Building from source

Use a Java 8 JDK and `bash build-legacy.sh` with the base JAR and compile dependencies listed in the [build guide](MINEAGE-BACKPORT.md#rebuild). After changing message defaults in Java, run `node generate-lang.js` to update the bundled language file.

## License

WorldGuard is distributed under the [GNU Lesser General Public License v3](LICENSE.txt). See [CONTRIBUTING.md](CONTRIBUTING.md) for contribution guidelines and [EngineHub](https://enginehub.org/worldguard) for the upstream project.
