# Upgrading and rolling back

This process applies from [release 1.0.0](https://github.com/Neige7/NeigeMobs/blob/main/docs/i18n/en/migrations/1.0.0.md) onward. For a fresh installation see [Getting started](getting-started.md). Treat a plugin update and a Minecraft world migration as separate operations. When changing game versions, use a separate environment and port definitions as described in [Compatibility](compatibility-1201.md).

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
