# Troubleshooting

Run `/neigemobs status` and `/neigemobs check` on the affected backend. Record the platform, `active-revision`, the on-disk `revision` and the location of the first diagnostic. Different revisions usually mean the files on disk have unpublished changes. Omit the leading `/` when running commands in the console.

## Plugin failed to start

| Symptom | What to check |
| --- | --- |
| Command missing | Find the first plugin error in the backend startup log. Check the [package table](compatibility-1201.md), Java version, plugin directories and duplicate JARs. Backend commands belong on the backend console. |
| Missing dependency or database unavailable | Install the full NeigeItems plugin. Confirm MySQLSaferModified has started and can create and access its tables. After fixing dependencies, fully restart the backend. |
| `PERMISSION_REQUIRED` | Status needs `neigemobs.status`. Removal needs `neigemobs.kill`. Checks and reloads need `neigemobs.admin`. |
| `INVALID_TARGET`, `KILL_FAILED` | For invalid targets, check the full UUID or namespaced definition ID. For removal failures, check backend logs, write access to `deaths.sqlite` and free space. The marker may already have committed. Check for new spawns before retrying. |
| `LEDGER_UNAVAILABLE`, `LEDGER_BUSY` | Check `ledger` in `/neigemobs status`, especially `ready`, `failed`, `queued`, `oldest-ms`, `rejected` and `claims`. Reduce spawns and removals during backlogs. Check for external writers and disk problems. After failure, stop, check matched backups, repair and restart. Never clear tables by hand. |
| `LEDGER_CAPACITY` | New registrations reached the limit. Wait for settlement and cleanup, then compare `ledger.lives` with `ledger.life-limit`. If the count remains high after crashes, [audit all saves offline](upgrading.md). |
| `PLAYER_OR_PERMISSION_REQUIRED` | Run the spawn command as a player with `neigemobs.spawn`. |

## Locate a YAML error

1. Use `/neigemobs describe action damage` to inspect the fields, units and event restrictions. Check the bundled [`drafts/damage.yml`](../../../../../server-plugin/src/main/resources/drafts/damage.yml) alone with `/neigemobs check action damage hurt`. Reload skips the drafts directory. Draft references resolve against live definitions.
2. Run `/neigemobs check` to compile all files on disk. Follow the file, path, line and column in `diagnostics`. Checking does not execute JS. A `failed` result blocks publication. An `unverified` result leaves a reference or behavior to confirm in the actual environment.
3. If you kept the [bundled guardian](../../../../../server-plugin/src/main/resources/mobs/guardian.yml), run `/neigemobs preview ruins:guardian half-health`. The five steps expect one counterattack on the highest-threat target at 51 → 50 health. A mob that only sends a warning fails that expectation. The preview covers this specific behavior and cannot simulate arbitrary world interactions.
4. Run `/neigemobs reload` after repairs and wait for the final response. With `applied: false`, any previous definitions stay active. For `BUSY`, wait for the current compilation before deciding whether to retry. If startup produced no valid definitions, fix and publish them, then restart to confirm version notices.

| Diagnostic | Remedy |
| --- | --- |
| `YAML_SYNTAX`, `UNKNOWN_FIELD` | Check indentation and quotes on the previous line, then compare field placement. Correct `seletor` to `selector`, for example. |
| `INVALID_ID`, `DUPLICATE_ID` | Use lowercase `namespace:name`. IDs within a category must be unique across subdirectories. Variable IDs allow 64 characters. Other definition IDs allow 128. |
| `UNKNOWN_REFERENCE` | Check the referenced directory and exact ID. Every branch of `ctx.cast` must resolve to a skill. Keep backups outside definition directories. |
| `EXTENSION_ARGUMENT` | The [skill extension](server-api.md#validate-skill-extension-arguments) rejected its argument. Check `params.argument` and the node's own `inputs`. A missing argument points to `params.id`. Add `argument` alongside `id`. |
| `EXTENSION_VALIDATOR` | The validator failed or registration changed during validation. Check add-on versions, startup order and registration. Look for a validator that depends on services available only after enable. |
| `EVENT_MISMATCH`, `NO_SELECTION` | Trace the calling event. The `spawn` event has no attacker. Select entities with `with-targets` before using `selected` in child actions. |
| `CYCLIC_SKILL`, `CYCLIC_DROP_TABLE` | Break the reference leading back to a parent. Even unreachable JS branches are checked. |
| `JS_CAST`, `JS_RESULT` | Review the [JS rules](javascript.md). Default actions can use `ctx.cast` with one literal skill ID. Conditions and filters must return booleans. Actions should return no value. |

## Definitions pass but behavior differs

- **Mob missing.** For `UNKNOWN_MOB`, check the active revision, ID and backend. Existing empty directories affect [bundled example](getting-started.md) generation. For `SPAWN_REJECTED`, try suitable open ground and check whether another plugin cancels the spawn.
- **An existing mob still has its old health limit.** Check a newly spawned individual. Reloading preserves the base attributes and phases of live mobs. For `BASE_MISMATCH`, restore the original species definition and reload the chunk. Give a new species a new ID.
- **Spawner stays idle.** Inspect `active` and `last` with `/neigemobs spawner ruins:post`. The default point starts disabled, and manual activation requires a request. For `CAPACITY`, check live, waiting and reserved slots. For `COOLDOWN`, request again after it expires. Check the world, landing site, loaded chunks and Folia region. See the [recipe](recipes.md).
- **No reward after death.** Confirm that death completed, then check weights, chances, empty rolls, recipients and NeigeItems IDs. Removing an entity does not count as a kill. See [Loot](loot.md).
- **A variable disappears on transfer.** Check the player UUID, database, stable backend ID and `storage`. The `local` and `shared` options differ in visibility. Wait for loading and lock acquisition. Never treat `BUSY`, `NOT_LOADED` or `LOCK_LOST` as a zero balance when awarding rewards.
- **Models or warnings are missing.** Run `/neigemobs status` as the affected player. Check `client-ready`, `views-ready`, the engine connection and resources separately. First verify that the skill runs using a vanilla mob and a text warning. See [Client effects](client-effects.md).

## Recover or report an issue

Preserve the current state first. If only YAML changed, restore the last working set of definitions, validate and reload. For worlds, occupancy, player data or death records, restore a consistent backup as described in [Upgrading and rolling back](upgrading.md).

When opening a [GitHub issue](https://github.com/Neige7/NeigeMobs/issues), include the platform, plugin versions, minimal configuration, reproduction steps, expected and actual results, and relevant diagnostics. Remove player identities and connection details before sharing.
