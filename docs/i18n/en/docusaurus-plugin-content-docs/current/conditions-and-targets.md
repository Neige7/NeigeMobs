# Conditions, selectors and target effects

To mark the nearest two visible players, put the timing checks in `conditions`, search with `selector` and reject unsuitable candidates in `filters`. `nearby` applies its count limit after filtering. An empty selection skips that action.

## Briefly highlight two players

Save this as `mobs/lookout.yml`. After losing health the lookout checks its remaining health and gives up to two visible players within 8 blocks the Glowing effect for 40 ticks. Each injury can repeat the check.

```yaml
# Lookout.
tutorial:lookout:
  # Use an iron golem.
  type: iron-golem
  # Bind a response to health loss.
  skills:
    # Run after surviving a hit.
    - trigger: hurt
      # Select once and reuse the result.
      type: with-targets
      # Run the children once per player.
      params: {mode: each}
      # Check the caster.
      conditions:
        # Enable at 80% health or below.
        - {type: metric, params: {property: health-percent, comparison: le, value: 80}}
      # Choose the nearest two from the caster's feet.
      selector: {type: nearby, params: {center: caster, radius: 8, limit: 2}}
      # Filter each candidate.
      filters:
        # Players only.
        - type: player
        # Require line of sight from the caster.
        - type: visible
      # Affect the player selected for this iteration.
      actions:
        # Apply a vanilla potion effect.
        - type: potion
          # Glow for 40 ticks.
          params: {effect: minecraft:glowing, duration: 40}
          # Use the current player.
          selector: {type: selected}
```

Check and reload, then use `/neigemobs spawn tutorial:lookout`. Have three players stand at different distances within 8 blocks. Bring the lookout below 80% health. The nearest two should glow. After the effect ends, block its view of the nearest player and deal more damage. The former third player should now qualify. Walls only exclude targets when you check visibility.

## Identify the subject

| Name | Meaning |
| --- | --- |
| `caster`, `trigger` | Skill owner and [event source](combat-events.md). An attacker usually supplies the source for `hurt`, but it may be absent. |
| `current-target`, `target-of-target` | The current pursuit target and the living entity pursued by that target. |
| `highest-threat`, `threat-table` | Highest valid threat or a list in `highest`, `lowest` or `random` order. Ties keep insertion order. Random picks are unique. List limit defaults to 128. |
| `parent`, `owner`, `children`, `siblings` | Direct summoner, owner, direct children or other children of the same summoner. See [bosses](bosses.md). |
| `vehicle`, `passengers`, `by-uuid` | Living mount, direct living passengers or a valid UUID given by `params.id` in this world. |
| `selected` | Targets kept by `with-targets` or an entity hit by a skill projectile. An entity selector returns the group. `subject`, `center` and `direction` use the first valid member. |
| `candidate` | The current candidate in [filter inputs](state-and-variables.md). Regular filters use it implicitly, without `subject`. |

Condition `subject` usually defaults to `caster`. Other choices are `trigger`, `current-target`, `highest-threat`, `parent`, `owner` and `selected`. AI candidate checks have no skill trigger or outer selection. Targets must be alive, in the same world and accessible from this region. Nested `with-targets` restores the outer group on exit. Delays retain original UUIDs without searching for replacements.

## Common conditions and filters

- `conditions` requires all entries by default. Nest `conditions` under `all`, `any` or `none` to require all, at least one or no matches. Evaluation short-circuits in order. `chance` takes `probability` from 0 to 1. `target-count` uses its own `selector` and `filters`, then compares the limited count with `comparison` and `value`.
- `state` tests booleans with `property` and `equals`, default true. Examples include `visible`, `on-ground`, `in-water`, `burning`, `blocking`, `sprinting`, `has-target`, `managed` and `night`. `metric` compares numbers using `property`, `comparison` and `value`, including `health-percent`, `distance`, `level`, `threat` and `contribution`. Operators are `eq/ne/lt/le/gt/ge`.
- `match` compares `property` with `value` for world, biome, `entity-type`, `mob-type`, `stance`, `last-signal`, `tag`, `permission` or `potion`. Missing numbers or text fail even negative comparisons. `wearing` checks a slot's `material` or `item`. `enchantment-level` compares enchantment levels.
- `faction` checks a named faction with `name`. `same-faction` compares the pursuit target with the caster by default. Two absent factions compare equal. Automatic targeting treats only a matching nonempty faction as friendly. Direct damage does not automatically prevent friendly fire.
- Useful filters also include `alive`, `exclude-self`, `exclude-trigger`, `player`, `visible` and `managed`. `entity-type` and `tag` take `name`, while `mob-type` takes `mob`. For custom checks see [inputs](state-and-variables.md) and [JS filters](javascript.md).

## Shapes and positions

`nearby` measures 3D distance to each entity's feet, including the boundary. `radius` is positive and at most 32 blocks. Results are deduplicated, filtered and sorted by `order: nearest` or `farthest`, with ascending UUIDs for ties. `limit` defaults to 32 and permits up to 128. The default `sphere` shape may include the caster. `ring` is a spherical shell with `inner-radius`. `cone` takes the full `angle`, default 90 degrees. `line` uses `half-width`, default 1 block. The last two exclude the center and take `direction` of `facing`, `trigger`, `current-target` or `selected`.

| Position selector | Usage |
| --- | --- |
| `position` | `center` defaults to fixed `origin`. `caster`, `trigger`, `selected`, `current-target`, `parent` and `owner` resolve live positions. `world-spawn` and `caster-spawn` use the world or entity spawn. Set `anchor` to `feet/eyes/floor`. `forward` follows caster facing, `x/y/z` use world axes and `predict-ticks` projects velocity for 0–32 ticks. |
| `location`, `spawner` | The former takes absolute `x/y/z` and an optional current `world` name. The latter uses `params.spawner` for a loaded local [spawner](spawning.md) center. |
| `formation` | Multiple summon points. Set `shape`, `points` and `radius` for 1–32 points. Shapes are `ring/arc/line/sphere/disc/cone/rectangle`. |
| `chunk-positions` | Summoning only. `chunk-radius` of 0, 1 or 2 repeats the same local block position across the center, 3×3 or 5×5 loaded chunks in this region. |

`distance-to` compares the distance to a single position selector. `cuboid` checks feet inside a box with inclusive lower bounds and exclusive upper bounds. `bounding-box-overlap` requires overlapping volume. `origin-visible` tests sight from the subject's eyes to the skill origin. All four work as conditions or filters. `origin-location` is a condition only and compares block coordinates by default.

## Apply effects to selected entities

`potion` defaults to 100 ticks and `level` starts at 1. Use `mode: remove` with `effect` for one effect, or `clear-potions` for all. `impulse` applies directional force, `velocity` uses world axes and `stun` can restrict AI, gravity, position and facing. `flag` toggles state, `tag` adds or removes scoreboard tags and `remove` skips players. See [combat](combat-events.md) for damage, healing and projectiles.

`move-to` and `teleport` direct the caster to a single point. Teleporting also requires every chunk touched by the destination bounding box expanded horizontally by three blocks to be loaded and local. Inspect options with `/neigemobs describe selector nearby` and `/neigemobs describe action potion`.
