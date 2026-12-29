# Getting started

Start with one administrator on a vanilla client. Spawn the bundled sentry wolf and watch it gain a shield at half health. This checks both definition loading and combat triggers. Custom models and animations can wait.

## 1. Choose the packages

Use **Assets** on [GitHub Releases](https://github.com/Neige7/NeigeMobs/releases). Keep all NeigeMobs files on the same release. See the [compatibility table](compatibility-1201.md) for the full filenames.

| Minecraft | Backend | Java | Optional client |
| --- | --- | --- | --- |
| 26.3 | Paper or Folia | 25 | NeoForge 26.3.0.117 |
| 1.20.1 | Paper | 17 | Forge 47.4.1 or, with NeigeMobs 1.0.1 and later, 47.3.0 |

Every backend needs three plugins in `plugins/`. Check existing dependencies first so each plugin has a single copy.

- **[NeigeItems](https://github.com/Neige7/NeigeItems-Kotlin/releases)** defines and creates items and supplies the server script engine. Download the full plugin for your Minecraft version. Version 1.22.3 bundles the same Nashorn 15.11.10 fork as the offline preview tool. No separate installation of Nashorn is required.
- **MySQLSaferModified** manages database connections, player locks and persistence. Both versions can use `MySQLSaferModified-1.2.7.jar` from the release.
- **NeigeMobs** uses the JAR marked `ServerPlugin` for your Minecraft version.

## 2. Prepare the database and start the server

1. On an existing server, follow [Upgrading and rolling back](upgrading.md) to make a backup. For a new database setup, start once with the two dependencies to generate their directories, then stop cleanly.
2. Configure MySQLSaferModified to use a MySQL database where it can create, read and write plugin tables. Backends sharing player variables need the same database and consistent player UUIDs. Give each backend a distinct, stable `server-id`. Even a single backend requires a working database.
3. Install the NeigeMobs server plugin. If players connect through Velocity, put the `Velocity-ProxyPlugin` JAR in the proxy’s `plugins/` directory and run the proxy on Java 25. Direct connections can skip the proxy step.
4. Start the backend first. Confirm both dependencies are enabled, then start the proxy. A clean installation creates definitions under `plugins/NeigeMobs/`. Check for version notices at the end of startup.
5. For enhanced displays, put the matching `ClientMod` in the `mods/` directory of the game instance the player actually launches. Custom models and animations use the optional [NeigeEngine](https://github.com/Neige7/NeigeEngine/releases) and its resources. See [Client effects](client-effects.md).

### bStats

Since 1.2.2, Paper and Folia backends use the bStats library in NeigeItems for project `36294`. Each backend registers once at startup. Running `/neigemobs reload` does not register again. The client mod and Velocity plugin do not report statistics. NeigeMobs keeps running if statistics fail to start.

When enabled, bStats periodically sends a random server identifier, player count, online mode, server name and version, NeigeMobs version, Java version, OS details and CPU core count. NeigeMobs adds no custom charts and sends no player names, player UUIDs, chat, mob definitions or death records.

To opt out, set `enabled: false` in each backend's `plugins/bStats/config.yml`, preserve the other fields and restart the backend. This also affects other plugins sharing the file.

## 3. Check the installation and spawn a mob

Commands below use in-game syntax. Omit the leading `/` at the console. Run `spawn` as a player in the game. See the [plugin descriptor](https://github.com/Neige7/NeigeMobs/blob/main/server-plugin/src/main/resources/plugin.yml) for commands and permissions.

| Command | Expected result |
| --- | --- |
| `/neigemobs status` | Both `neige-items` and `database-ready` are `true`. The `active-revision` identifies the live definitions. With the engine absent, `neige-engine` is `false`. |
| `/neigemobs check` | Compiles all definitions on disk. A fresh installation should return `status: passed`. This leaves the live definitions unchanged. |
| `/neigemobs spawner ruins:post` | The bundled manual spawner has `active: false` and will stay idle. |
| `/neigemobs spawn ruins:sentry` | A wolf with 40 health appears at your feet. The command returns its `uuid`. |

In an open area, bring the wolf from above 20 health down to 20 or less without killing it. The first crossing sends a warning and grants 4 absorption points. Further hits do not renew the shield. The [sentry](../../../../../server-plugin/src/main/resources/mobs/sentry.yml) calls a [separate skill](../../../../../server-plugin/src/main/resources/skills/last-stand.yml). Existing data directories may lack these examples. In that case, add [your first mob](first-mob.md) directly.

Operators get all four permissions by default. `neigemobs.status` reads status, `neigemobs.spawn` spawns at the player’s location, `neigemobs.admin` covers inspection, validation, preview and reload, and `neigemobs.kill` controls removal separately. For `UNKNOWN_MOB` or a missing active revision, see [Troubleshooting](troubleshooting.md). For local builds, see the [source guide](source-guide.md).

## Remove mobs

Players and the console can remove mobs across all worlds on the current backend, including unloaded mobs. Check the scope on a copy first. Reloading cannot undo a clear.

| Target | Command |
| --- | --- |
| One mob | `/neigemobs kill <UUID>` with the full UUID returned by `spawn` |
| One definition | `/neigemobs kill ruins:sentry` leaves other definitions of the same vanilla species alone |
| All NM mobs on this backend | `/neigemobs killall` |

The reply's `matched-active` counts newly marked loaded targets. Even when it is zero, removal covers unloaded targets, including definitions removed from configuration. Removing a UUID deletes its live entry. Clearing a type or the whole backend changes the corresponding generation. See [upgrading](upgrading.md) for older saves.

Loaded targets leave in batches. Unloaded targets are removed on their next load without forcing any chunks to load. Removal skips death skills, rewards and death cooldowns. Spawners stay active, so disable them first if you want to prevent replacements. See the [server API](server-api.md) for add-ons.
