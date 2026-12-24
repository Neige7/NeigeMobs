# Attributes and levels

Set the level-one base values in `mobs/`. Use `params.level-modifiers` for the amount each attribute gains per level. Several camps can then share one mob definition while each [spawner](spawning.md) adjusts difficulty for its party size.

## A wolf that grows stronger when hit

Save this as `plugins/NeigeMobs/mobs/veteran.yml`. The wolf starts at level four and gains one level each time it survives a damaging hit. This example makes health changes easy to observe. Add a [condition](conditions-and-targets.md) to cap the level for regular play.

```yaml
guide:veteran: # A veteran that gains levels.
  type: wolf # Keep the wolf's behavior.
  params: # Initial settings.
    level: 4 # Starting level.
    attributes: # Level-one values.
      max-health: 100 # Maximum health at level one.
      attack-damage: 10 # Attack damage at level one.
    level-modifiers: # Gains per level.
      max-health: 10 # Gain 10 maximum health.
      attack-damage: 2 # Gain 2 attack damage.
  skills: # Bind a skill to damage taken.
    - trigger: hurt # Run after surviving a hit.
      type: set-level # Change the caster's level.
      params: # Level calculation.
        mode: add # Add to the current level.
        value: 1 # Gain one level.
```

Run `/neigemobs check` and `/neigemobs reload`, then use `/neigemobs spawn guide:veteran` in an open space. **The base value is the level-one value + gain per level × (level − 1)**. This table assumes no other modifiers.

| When | Level | Maximum health | Base attack damage |
| --- | --- | --- | --- |
| On spawn | 4 | 130, at full health | 16 |
| After surviving the first hit | 5 | 140, current health stays at its post-hit value | 18 |
| After surviving another hit | 6 | 150, still no automatic healing | 20 |

With no other wolves nearby, use `/data get entity @e[type=minecraft:wolf,sort=nearest,limit=1] Health` to read current health. Expect 130 at spawn and less than 130 after taking damage. To heal on level-up, add a `heal` action. Lowering the maximum clamps current health to the new cap.

## Where to set each value

| Goal | Setting | Behavior |
| --- | --- | --- |
| Set base attributes | `params.attributes` | You can also set maximum health with `params.max-health`. Use only one location for it |
| Pick a starting level | `params.level`, default 1 | Positive decimals are valid. A spawner can override it. Movement and reloads leave existing levels intact |
| Toggle entity behavior | `params.options` | `persistent` controls saving. `remove-when-far-away` controls despawning at a distance. `ai-enabled` and `aware` control AI and awareness separately |
| Change level in play | `set-level` with `mode` set to `set`, `add`, `subtract`, `multiply` or `divide` | Both operand and result must be finite and positive. Use `metric` with `property: level` for a subject or `ctx.level` for the caster in a [script](javascript.md) |
| Change a base value | `attribute` with `name`, `mode`, `value` and an entity selector | Supports `set`, `add` and `multiply`. For a scaling attribute, this recalculates the level-one base |
| Apply a temporary bonus | `attribute-modifier` with `name`, `operation`, `amount`, `id`, `duration` and an entity selector | Use `add-number`, `add-scalar` or `multiply-scalar`. Reusing the same target, attribute and ID replaces the modifier |

For example, adding 3 to base attack damage at level four changes 16 to 19. At level five it becomes 21. Restoring a saved mob preserves its base values without applying the bonus twice. A modifier with `duration` from 1 to 1200 counts active ticks of the caster. A successful reload clears temporary effects. Omit the duration or set it to 0 to save the modifier with the entity.

## Cross-version settings

Run `/neigemobs describe mob wolf` to list `attributes` and `mob-options` on your server. Both versions accept these 13 names.

```text
armor armor-toughness attack-damage attack-knockback attack-speed
flying-speed follow-range jump-strength knockback-resistance luck
max-health movement-speed spawn-reinforcements
```

The 40 attributes on 26.3 include `scale`, `gravity` and `step-height`. Under `attributes`, `gravity` is a number. Under `options`, it is a switch. [1.20.1](compatibility-1201.md) rejects attributes it does not support.

The [species](mob-types.md) and [AI goals](ai-goals.md) determine how attributes affect gameplay. Giving a cow `flying-speed` won't teach it to fly. Custom melee uses `melee.params.interval` for attack timing and `amount: attack-damage` for final attack damage including modifiers. Damage reduction still applies on hit.
