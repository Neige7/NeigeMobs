# Upgrading and rolling back

This process applies from [release 1.0.0](https://github.com/Neige7/NeigeMobs/blob/main/docs/i18n/en/migrations/1.0.0.md) onward. For a fresh installation see [Getting started](getting-started.md). Treat a plugin update and a Minecraft world migration as separate operations. When changing game versions, use a separate environment and port definitions as described in [Compatibility](compatibility-1201.md).

## Map arguments in 1.5.0

Upgrading NeigeMobs alone [requires no manual migration](https://github.com/Neige7/NeigeMobs/blob/main/docs/i18n/en/migrations/1.5.0.md). If an add-on adopts [map arguments](server-api.md#map-arguments), update its `params.argument` entries. Restart, confirm the type with `/neigemobs describe` and run `/neigemobs check` before reloading. Restore matching add-ons and skills together when downgrading.

## Skill extension validation in 1.4.0

[No manual migration is required](https://github.com/Neige7/NeigeMobs/blob/main/docs/i18n/en/migrations/1.4.0.md). `SkillExtensions.Handler` adds an optional [`validate` method](server-api.md#validate-skill-extension-arguments). Previously compiled add-ons and existing lambdas remain compatible. The client and proxy protocols are unchanged.

After backing up and updating as described below, wait for add-ons to start. Verify their registrations with `/neigemobs describe` and run `/neigemobs check`. For `EXTENSION_ARGUMENT`, correct the parameter at the [reported location](troubleshooting.md#locate-a-yaml-error). A failed reload keeps the previous definitions active. If startup reports `unverified`, check again after the add-on registers. To roll back, restore matching add-ons and configurations. Older versions skip this check.

## Script engine in 1.3.1

[No manual migration is required](https://github.com/Neige7/NeigeMobs/blob/main/docs/i18n/en/migrations/1.3.1.md). Offline tools use Nashorn 15.11.10. Install the full NeigeItems 1.22.3 plugin to use the same engine on the backend. Restart, run `/neigemobs check` and trigger an existing JS skill to verify its targets and effects.

## Add-on API and events in 1.3.0

No manual migration is required. Update the backend and restart. Existing add-ons can keep using `getMobs()`. When adopting the [new events](server-api.md), consolidate payouts that require a committed death in `NeigeMobDeathSettledEvent`. Verify normal death, cancellation and administrative removal on a test server. Remove add-ons requiring 1.3.0 before rolling back.

If your add-on uses Java record patterns to deconstruct `ScriptCall.Command`, use the `rule()` and `target()` accessors or include the nullable third component `skillId` when recompiling. The two-argument constructor remains available. YAML and JS calls are unaffected.

## Basic statistics in 1.2.2

Backends now use [bStats](getting-started.md#bstats) under project ID `36294` and respect the existing shared setting. No manual migration is required. Mob definitions and the life ledger format are unchanged.

## Capacity and offline checks in 1.2.1

No manual migration is required. An ordinary unload before vanilla death starts cancels the claim. Registration is checked again even if the server reuses the Java object. A crash before cancellation commits still leaves an unresolved claim.

A crash after registration but before the world saves the mob can leave an orphan. Legitimate unloaded mobs also have rows, so age cannot identify orphans. In `/neigemobs status`, `ledger.lives` includes accepted births and rows awaiting cleanup. A warning appears near 90% of `life-limit`. At 1,048,576 rows new births pause until space is released. Existing mobs can still recover and settle. Adoption of old snapshots can exceed this limit. File size has no fixed bound.

### Investigating possible orphan rows

1. Stop the backend and back up all dimensions, worlds and plugin data together. Verify that all inputs are complete and from the same point in time. The tool checks world UUIDs registered since 1.2.1. It cannot detect historical unregistered worlds, missing entire region files or third-party storage. Keep the original ledger in those cases.
2. Use JDK 25 and the 26.3 libraries in the [source build environment](source-guide.md) for both save formats. Supply the ledger followed by **all** world roots containing `level.dat` and `session.lock`. Modern dimensions usually share a single root. The example uses three roots for 1.20.1.

```text
gradlew.bat -Pplatform_root=E:/NeigeServer/test :server-plugin:ledgerAudit --args="D:/backup/plugins/NeigeMobs/deaths.sqlite D:/backup/world D:/backup/world_nether D:/backup/world_the_end"
```

3. Review candidate UUIDs. The read-only scan includes entity regions, external chunks, nested passengers and player vehicles. A locked world, missing registered world, duplicate identity, read failure or pending claim stops the check. **Absence from the supplied files alone cannot prove death.** Stop if uncertain.
4. After verification, append a space and the printed `--copy=...` inside the same argument quotes. Another scan must find the same worlds and candidates before creating `reconciled.sqlite` alongside the original. The copy removes those registrations, slots and encounter members without crediting kills or cooldowns. The original ledger stays in place.
5. Test on a separate stopped copy first. Keep the original database and its sidecars such as `-wal` and `-shm` together in the backup. Use the new file as `deaths.sqlite` on that copy. Verify unloaded mobs, passengers, slots and encounters. Restore the full matching backup on any discrepancy. Never apply an old audit copy after the world has continued running.

## Life registration in 1.2.0

No manual migration is required. Startup creates `mob_lives` in the existing ledger. On first load, V1–V3 snapshots are checked against removal generations and historical deaths. Registration and the adoption marker commit together. A replayed snapshot of an adopted mob cannot recreate a deleted life. V4 requires a live row matching the UUID, definition and generation, with no pending claim. Unloading preserves the row.

New deaths delete live rows. The old `deaths` table stops growing. During migration, removing unregistered legacy UUIDs requires up to 65,536 extra exclusions. Further such requests fail at the limit. An intentional `killall` permanently ends legacy adoption and allows background reclamation of historical rows. **Never clear mobs just to upgrade or compact the database.**

Check `ledger.ready` in `/neigemobs status`. Spawns, activation and settlement pause if the ledger is unavailable. Restoring an older world with the latest ledger rejects confirmed deaths. Rolling back the ledger loses later history. A mob registered before the world ever saved it can leave an orphan row. Age alone cannot identify orphans. Verify all world data and the exact UUID before individual removal. SQLite may reuse free pages without shrinking the file.

## 1. Review the scope before shutdown

- Read the target [release notes](https://github.com/Neige7/NeigeMobs/releases) and the `migrations/` directory in its server JAR. Record current plugin and dependency versions, the `active-revision` from `/neigemobs status`, and the mob and spawner IDs to verify.
- Saved mobs use their definition ID and vanilla species for restoration. Keep the species for existing IDs. To change species, create a new ID and plan how to retire existing individuals.
- Variable IDs include the namespace and colon in their 64-character limit. Rename definitions, references and storage keys together. The `neigemobs_variables.name` column also stores a two-character `s/`, `l/` or `g/` prefix. Avoid truncation and collisions with existing progress.

## 2. Make a restorable backup

Have players disconnect. If you use a proxy, stop accepting connections. Shut down all backends sharing the player database cleanly and wait for pending writes to finish. Capture the following together and verify restoration on a copy.

| Include | Why it matters |
| --- | --- |
| Original backend, proxy and client JARs and configuration | Restore the same plugin, protocol and resource set during rollback. |
| Every backend’s complete worlds and `plugins/NeigeMobs/` directory | Worlds hold mobs, their generation, phases and persistent mob variables. The `deaths.sqlite` file tracks lives, claims, legacy exclusions, generations, occupancy, cooldowns and encounter progress. The `variables.sqlite` file holds local variables. Include any SQLite sidecar files and `version.txt`. |
| Player data in MySQL and the stable identities of the backends | Preserve the mapping between player UUIDs, backend partitions and shared values. Coordinate shared progress restoration across backends. |
| NeigeItems definitions and optional NeigeEngine resources | Keep the same item and model IDs linked to the correct content. |

## 3. Replace and verify

1. Move old JARs out of the loading directories and install matching platform files from one release. Preserve current configurations. Compare new examples against existing definitions before merging them to avoid duplicate IDs in the same category.
2. Start the backends and wait for startup to finish. Review the version notices. Run `/neigemobs status` and `/neigemobs check`. After any configuration changes, run `/neigemobs reload` and verify `applied: true` and the `active-revision`.
3. After restart, check original mob phases, spawner occupancy, persistent variables and drops. Have the same player reconnect. On a network, also verify backend-local and shared values. Check [client status](client-effects.md) and what players see.
4. Another start on the same release normally skips migration notices. If definitions failed validation at startup, fix them and complete another full restart to verify that the version record advances.

## Understanding version notices

The `version.txt` file records the version whose notices were delivered. A fresh installation writes the marker after startup. Existing data without a marker triggers a review of the bundled migration history. Upgrades report intervening releases in order. The same version stays quiet, and a downgrade preserves the higher marker. Avoid deleting or editing the marker to skip checks.

Read informational notices. For warnings or severe notices, open the `迁移指导…/README.md` path printed in the log and review the listed files and steps. Informational notices alone do not create a guide directory. Version checks leave your gameplay YAML untouched. If the marker changes during startup or writing fails, check directory permissions and available space. See [Troubleshooting](troubleshooting.md).

## 4. Roll back

If you find missing data, duplicate rewards or failed entity restoration, stop incoming connections and the affected backends. Preserve the current state for diagnosis. Restore the JARs, configuration, worlds, local databases and shared player data from the same backup. Restoration discards changes since that backup, so identify any progress you need to retain first. Restart and repeat the verification steps. Never open a world saved by a newer Minecraft version in an older game version.
