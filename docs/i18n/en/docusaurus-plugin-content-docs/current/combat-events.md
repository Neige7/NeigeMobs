# Events and combat resolution

In 1.2.0 a lethal result pauses the mob until a durable claim commits. Vanilla death then continues on the owning region. Repeated hits are ignored while waiting. Vanilla totems still run during damage processing. Cancellation by `dying` or another plugin restores the live row before combat resumes. Even setting health to zero directly can span ticks.

A crash before the claim commits allows recovery from the last save. No death event has been dispatched yet. A crash after the claim but before settlement or cancellation commits closes the life on restart. Its slot and encounter membership are released without rewards, kill credit or a new cooldown. This can also remove a mob whose death had just been cancelled. See [Upgrading](upgrading.md).

Use `before-damage` to cap a lethal hit, `hurt` to react to actual health loss and `dying` to grant a revival. These timings work together. See [skill bindings](skill-system.md) for the `skills` list.

## Stop a boss at half health

Save this as `mobs/keeper.yml`. During phase one, a hit can bring the keeper down to half health. In phase two it can revive while the binding is ready.

```yaml
# Two-phase keeper.
tutorial:keeper:
  # Use an iron golem.
  type: iron-golem
  # Start with 100 maximum health.
  params: {max-health: 100}
  # Cap damage and then react to health loss.
  skills:
    # Resolve incoming damage.
    - trigger: before-damage
      # Set a health floor.
      type: health-floor
      # Keep at least half health.
      params: {unit: percent, value: 50}
      # Protect phase one only.
      conditions:
        # Check the current phase.
        - {type: phase, params: {equals: 1}}
    # React to health loss while alive.
    - trigger: hurt
      # Change phase before warning observers.
      type: sequence
      # Restrict this transition to the first crossing.
      conditions:
        # Require phase one.
        - {type: phase, params: {equals: 1}}
        # Move from above 50% to 50% or below.
        - {type: health-crossing, params: {percent: 50}}
      # Start phase two.
      actions:
        # Enter phase two.
        - type: set-phase
          # Phase number.
          params: {phase: 2}
        # Warn observers.
        - type: warn
          # Message text.
          params: {message: "Shield broken"}
    # Before death is recorded.
    - trigger: dying
      # Prevent another revival for 600 ticks.
      cooldown-ticks: 600
      # Prevent this death.
      type: revive
      # Return with 10 health.
      params: {unit: points, value: 10}
      # Allow revival only in phase two.
      conditions:
        # Check the phase number.
        - {type: phase, params: {equals: 2}}
```

Check with `/neigemobs check`, reload and use `/neigemobs spawn tutorial:keeper`. Bring it down to 50 with normal attacks. Expect one warning. A subsequent lethal hit should leave it at 10 with no death drops. Another lethal hit within 600 ticks should trigger [drops](loot.md). Restarting or reloading successfully clears the binding cooldown.

## What each side can change

1. NeigeMobs skips cancelled Bukkit events. At `HIGHEST` priority it runs the attacker's `before-attack`, then the victim's `before-damage`. Vanilla projectiles can use the locally available shooter. Healing runs `before-heal`.
2. `modify-amount` applies `mode: set`, `add` or `multiply` with `value` to the current base amount, clamped to zero. `cancel-event` cancels the original event and normally stops dispatch. Set `params.stop: false` to continue on this side and test `event-cancelled`. Attacker cancellation skips the victim side. `cancel` stops the actions only. Zero base damage can still produce hit feedback.
3. Match damage with `damage-cause`, for example `cause: entity-attack`. Write a case-sensitive `params.tag` using `tag-damage`. Later nodes on either side of this hit can test `damage-tag`. Tags expire with the event.
4. `health-floor` is exclusive to `before-damage`. It limits final damage after armor, resistance and absorption. The highest floor wins. At or below it, damage is cancelled without healing. Later plugins can still make changes. Direct health writes and removal bypass the floor.
5. In `dying`, the last `revive` wins. Both revival and the floor use `unit: points` or `percent`. Percentages are positive and capped at 100. Revival skips death bookkeeping, drops and child death notification. Net health loss can still trigger `hurt`.

As a condition, `event-amount` also needs `comparison` and `value`. As an [input](state-and-variables.md), choose the `source` only. Both it and `event-cancelled` are available during the three `before-` events above.

| `source` | Value |
| --- | --- |
| `current` | Default. Current base amount including preceding edits. |
| `original` | Base amount on entry to the plugin listener. Both sides see the same value, including earlier plugin edits. |
| `incoming-final` | Damage only. Snapshot of final damage on entry to this side. The defender takes a fresh snapshot. Later edits on this side leave it unchanged. |

Besides applicable resolution actions, synchronous hooks and `dying` permit only `sequence`, `cast`, `cancel`, `set-faction`, `set-stance`, `bar-create`, `bar-set` and `bar-remove`. Read-only JS conditions are allowed. `death` permits these common actions plus `signal`, `damage`, `heal`, `attribute`, `attribute-modifier`, `speed` and `velocity`. Stopping actions then cannot undo death. Indirect calls are checked too.

## Event reference

As a binding field, `trigger` names an event. As a selector, it resolves the event source, which can be absent. Normal queued notifications run on the recipient's active tick, too late to cancel the original event. `hurt` depends on actual health loss and `death` on confirmed death.

| Binding | Timing and source |
| --- | --- |
| `spawn`, `load`, `spawn-or-load` | First active tick after creation or restoration. The third accepts both. Reloading definitions does not fire `load`. |
| `ready` | After `spawn` and a confirmed slot at a [fixed or area spawner](spawning.md). Direct spawning, summoning, restoration and natural replacement skip it. |
| `timer`, `signal` | Require sibling `interval` or `signal` respectively. Signals match exact names and can resolve a live sender. |
| `before-attack`, `before-damage`, `before-heal`, `dying` | Synchronous. Sources are the victim, damage source, none and lethal source respectively. |
| `hurt`, `attack`, `combat` | Survived health loss, dealt positive uncancelled final damage, or either. Source is the other party. Only `hurt` permits `health-crossing`. |
| `healed` | Accepted positive healing. Maximum health still caps the actual gain. |
| `enter-combat`, `drop-combat` | Check for changes in valid threat targets on first activity and every 10 active ticks. Entry supplies the top threat. Brief encounters may go unnoticed. |
| `target-change`, `targeted` | Changed or cleared pursuit target, or became a target. Sources are the new target or none, and the targeting entity. |
| `death`, `child-death` | Confirmed death can provide the lethal source. The parent receives a notification after a direct child's death frees its slot. Timeout and removal do not count. |
| `kill`, `kill-player` | Successful kill. Both can run for a player victim. Their UUID may remain, but a dead victim cannot be selected as a live target. |
| `shoot`, `projectile-throw`, `trident-throw` | Vanilla arrow-like projectile, any vanilla projectile or trident launch. `shoot` may provide the shooter's pursuit target. |
| `projectile-hit`, `bow-hit`, `trident-hit`, `projectile-land` | Positive damage from a vanilla projectile, arrow or trident supplies the victim. The last event indicates block contact. |
| `skill-hit` | A hit reducing health or absorption from direct skill damage or a skill projectile. Action-only projectiles count after immunity checks. Source is the entity hit. |
| `interact`, `tame`, `breed`, `sheared` | Main-hand interaction, taming, breeding and shearing. Sources are the player, owner, other parent and player respectively. |
| `mount`, `dismount`, `dismounted` | Rider mounts, rider leaves, mount loses its rider. Source is the other party. |
| `teleport`, `portal` | Teleport event and uncancelled portal request with a destination. The portal source is self. Transfer may fail, and replacement entities may lose pending notifications. |
| `thrown-by-mechanic` | After `impulse` writes velocity away from the caster with `direction: away`, the managed target receives the caster as source. Even zero displacement may count. Disable with `notify-thrown: false`. |
| `effect-apply`, `effect-remove`, `item-pickup`, `item-drop` | Potion effect added or replaced, effect removed, item picked up or dropped. |
| `prime`, `explode`, `creeper-charge` | Priming, explosion and creeper charging. Use `death` for final actions because an exploding recipient may already be gone. |

Signals and notifications share a 32-entry queue per mob with up to 8 consecutive hops. Successful reloads invalidate old messages. Selection requires access in the current region. See [boss coordination](bosses.md).

## Damage, healing and skill projectiles

- `damage`, `heal`, `set-health` and `absorption` take entity selectors. `amount` defaults to points. `unit: health-percent` or `max-health-percent` uses current or maximum health, with 25 meaning one quarter. `set-health` writes directly and zero kills. `absorption` takes `mode: set` or `add` with an optional `limit`. `heal` can cap shields from excess healing with `overheal-percent`.
- `damage` applies its full amount to each target by default. `distribution: split` divides by the filtered count and never redistributes lost shares. `amount: attack-damage` or `base-attack-damage` can take a positive `multiplier` in points mode. Projectiles read the [attack attribute](attributes-and-levels.md) on impact.
- `projectile` requires `range` up to 128 blocks per segment and at least one of `amount` and `actions`. `linear` flies straight and `homing` turns toward the original target each tick. Both need `speed` of 0.25–32 blocks per tick. `ray` traces the full segment next task tick and omits speed. The first living entity or solid collision can intercept it. Unloaded or foreign regions stop it. Simulation runs on the server.
- `immunity: 2s` limits repeated hits by caster, `group` and victim UUID. `jumps` adds 1–8 segments toward the nearest unhit living entity within `jump-radius`, default 6 blocks. Chains ignore the initial filters and factions. Impact `actions` receive the collision point as origin plus `trigger` and `selected`. The separate `skill-hit` notification uses the caster as origin.

Threat and [loot contribution](loot.md) have separate tables of up to 128 UUIDs each. Ordinary hits use actual health loss. Lethal hits credit remaining health before the blow. `threat` changes scores for selected targets using `mode` and `value` with `set/add/multiply/divide/remove/reset`. `clear-threat` empties the table, `clear-target` clears pursuit and `clear-path` stops navigation. `disengage` clears all three while keeping contribution. `taunt` moves the caster to the top of a selected managed mob's threat table. Actual target changes depend on [AI](ai-goals.md).
