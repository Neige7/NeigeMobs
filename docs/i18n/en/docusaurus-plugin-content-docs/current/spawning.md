# Spawners, capacity and starting levels

A spawner determines where mobs appear, how many can be active and what level they start at. Start with a disabled point and request a spawn from a skill. Check placement and cooldown before enabling automatic spawns.

## Build a manual outpost

Define a guard and a villager in `plugins/NeigeMobs/mobs/post.yml`. The villager requests reinforcements whenever it survives a hit.

```yaml
guide:post-guard: # Outpost guard.
  type: wolf # Use a wolf.
  params: # Base settings.
    max-health: 40 # Maximum health at level one.
    level-modifiers: # Per-level gains.
      max-health: 5 # Add five health points per level.
guide:caller: # Villager who calls for help.
  type: villager # Use a villager.
  skills: # Call for help.
    - trigger: hurt # After surviving a hit.
      type: activate-spawner # Request a batch.
      params: # Request settings.
        spawner: guide:post # Use the point below.
```

Save the following in `plugins/NeigeMobs/spawners/post.yml`. Replace the world name and coordinates. Use the height of the mob's feet for `y`. Choose solid support below and passable, dry blocks at foot and head height. This check does not simulate the full bounding box, lighting or biome restrictions.

```yaml
guide:post: # Outpost ID.
  type: fixed # Fixed location.
  params: # Spawn settings.
    mob: guide:post-guard # Use the guard definition.
    world: world # Replace with your world name.
    x: 0.5 # Block center on the X axis.
    y: 64 # Height of the mob's feet.
    z: 0.5 # Block center on the Z axis.
    active: false # Enable after checking the location.
    activation: manual # Spawn only on request.
    capacity: 1 # Allow one guard at a time.
    cooldown: 30s # Wait 30 seconds after confirmed death.
    level: 3 # Starting level before scaling.
    scaling-range: 16 # Count players within 16 blocks of the center.
    level-per-player: 1 # Add one level per player.
```

1. Run `/neigemobs check` and `/neigemobs reload`. Near the point, run `/neigemobs spawn guide:caller`. Hit the villager lightly, then run `/neigemobs spawner guide:post`. Confirm `active` is `false` and no guard appeared.
2. Set `active` to `true`, check and reload. A `manual` point still requires a request. Hit the villager lightly. Exactly one wolf should appear. Request again and check that `last` reads `CAPACITY`.
3. Kill the wolf. A request within 30 seconds should report `COOLDOWN`. Try again after the cooldown. For automatic spawns, change `activation` to `nearby` and reload. To pause spawning, set `active` back to `false`. Existing guards, occupied slots and cooldowns remain intact.

## Choose a type and activation method

| `type` | Use |
| --- | --- |
| `fixed` | Use `x`, `y` and `z` in the specified world |
| `area` | Add `radius` to sample uniformly over a horizontal disc at the same height. The chosen point must be loaded |
| `natural` | Set `source` to the original species, default `zombie`. Only `NATURAL` spawns qualify. The rule checks 3D distance from the center and cancels the original spawn only after a successful replacement. Matching rules run in ID order |
| `encounter` | A [server extension](server-api.md) supplies the party or room identity. Combine fixed and area points into waves, elites, escorts and reinforcements triggered by alert levels |

- Set `mob` to one ID or use `pool` to map up to 64 mob IDs to integer weights from 1 to 128. Choose one of these settings.
- Fixed and area points default to `activation: nearby` with a `player-radius` of 24 blocks. `always` allows attempts without players. `manual` accepts requests only. The automatic `interval` defaults to 100 ticks. `batch` defaults to 1 and allows up to 8. Spawners never force chunks to load.
- The `activate-spawner` action requests a batch and skips the automatic proximity requirement. The point must be active and pass capacity, cooldown and placement checks. A failure stops the batch and leaves earlier successes in place. To toggle a point temporarily, use `set-spawner-active` with `params.spawner` and a boolean `params.value`. A successful reload or restart restores the configured setting.
- Points in the same world and `group` share one `capacity` and must declare the same value. Each mob uses `cost` units, default 1. The group defaults to the point ID. Occupied capacity equals `reserved + live + waiting`. Unloading keeps the slot and restoration reuses it. Only a confirmed death starts the original point's cooldown. Back up `deaths.sqlite` with the world.
- [Administrative removal](getting-started.md) releases matching slots without awarding encounter kills. Pre-1.1.0 slots did not record the chosen type. A type clear releases those legacy slots when the corresponding mobs first load. UUID and backend-wide clears release them immediately.
- In 1.2.0, registration, occupancy and encounter membership commit together. Confirmed death deletes the life, frees the slot and updates the original cooldown and encounter progress in one transaction. Runtime inspection includes queued changes. A protected mob enters combat only after registration commits. For `LEDGER_UNAVAILABLE`, see [Troubleshooting](troubleshooting.md).

## Calculate the starting level

With two eligible players within 16 blocks of the center, the example wolf starts at level 5 instead of 3 and spawns with 60 health under the [level formula](attributes-and-levels.md). Omit the spawner's `level` to use the mob definition's level. `scaling-range` defaults to its maximum of 32 blocks. It counts valid living players accessible in the local region, independently of the automatic activation radius.

Enable `world-scaling: true` to add `world-scale-base`. A positive `world-scale-per-blocks` also adds the horizontal distance from the actual spawn location to world spawn divided by that value, retaining fractions. Below Y 0, add `world-scale-below-zero` as well. With world scaling enabled, the minimum final level is 0.0001. Moving, restoring or reloading a mob leaves its starting calculation intact.

Spawner `conditions` can use [JS](javascript.md) or `extension` after capacity is reserved. `ctx.players` is 0 when no players qualify and `null` if counting is unavailable. `ctx.spawnLevel` holds the final level for this spawn. There is no caster yet. Confirmed fixed and area spawns run `spawn` before `ready`. To identify the source in a mob skill, use `match` with `property: spawner`. A replacement for a natural spawn may have `spawn-reason` set to `custom`.

## Read the status

Check `active`, `last` and group usage with `/neigemobs spawner guide:post`. `UNLOADED` means an unavailable chunk, `UNSAFE` means unsuitable terrain and `NO_PLAYER` means the automatic proximity check failed. `NO_PLAYER_COUNT` means the center needed for scaling cannot be read safely. On Folia, a skill needs access to both the loaded center and the chosen location in the same world and region. `SPAWNER_CHAIN` indicates a repeated point, a chain longer than eight points or a recursive request inside a spawn callback.
