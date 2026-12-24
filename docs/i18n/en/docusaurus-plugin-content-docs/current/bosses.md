# Multi-phase bosses and guards

Before building a boss encounter, decide how to handle two cases. Can a heavy hit skip the guard phase? Can players finish the fight if a guard disappears without dying?

## Start with one guard

Save both definitions in `plugins/NeigeMobs/mobs/captain.yml`. The captain summons a wolf the first time its health drops through 70%. The living wolf blocks normal damage to the captain. The guard itself provides the protection, so the phase only needs to prevent repeat summons.

```yaml
guide:captain: # Boss ID.
  type: iron-golem # Use an iron golem.
  params: # Starting values.
    max-health: 100 # Start at 100 health.
  skills: # Bind actions to events.
    - trigger: before-damage # Before health is lost.
      type: health-floor # Set a health floor.
      conditions: # Protect only the first phase.
        - type: phase # Check the phase.
          params: # Phase requirement.
            equals: 1 # Starting phase.
      params: # Floor settings.
        unit: percent # Percentage of maximum health.
        value: 65 # Leave at least 65%.
    - trigger: hurt # After surviving the hit.
      type: sequence # Change phase before summoning.
      conditions: # Require both conditions.
        - type: phase # Check the current phase.
          params: # Phase requirement.
            equals: 1 # Prevent a second summon.
        - type: health-crossing # Detect a downward crossing.
          params: # Threshold settings.
            percent: 70 # Trigger above the floor.
      actions: # Run in order.
        - type: set-phase # Change phase.
          params: # New phase.
            phase: 2 # Stop applying the floor.
        - type: summon # Summon a temporary guard.
          params: # Summon settings.
            mob: guide:escort # Reference the wolf below.
            duration: 400 # Last at most 400 ticks.
            owner: caster # Make the boss the owner.
            threat: share # Share the live threat table.
            protect-parent: true # Protect the parent while alive.
          selector: # Select a spawn point.
            type: position # Offset the cast origin.
            params: # Use world axes.
              x: 3 # Move three blocks along positive X.
guide:escort: # Temporary guard ID.
  type: wolf # Guard species.
  ai: # Guard behavior.
    type: replace # Replace vanilla goals.
    goals: # Attack the highest threat.
      - type: highest-threat # Read the shared table.
      - type: chase # Pursue the enemy.
      - type: melee # Attack in melee range.
```

1. Run `/neigemobs check` and `/neigemobs reload`. Find level ground with at least three clear blocks in the positive world X direction. Run `/neigemobs spawn guide:captain`.
2. Hit the captain at full health hard enough to remove at least 35 health points. `before-damage` first sets a floor of 65, then `hurt` detects the crossing at 70%. **Keep the floor below the threshold** so a heavy hit can trigger the next phase.
3. While the wolf lives, hit the captain again. Its health should hold steady. Kill the wolf or wait 400 active ticks. The captain should take damage again. Heal the captain and cross 70% once more. Phase 2 prevents another summon. Direct entity removal and direct health changes bypass this protection.

## Expand to a pair of guards

Save the [full gatekeeper example](https://github.com/Neige7/NeigeMobs/blob/main/examples/boss/mobs/warden.yml) as `mobs/warden.yml`. Check and reload, leave five clear blocks on either side along the X axis, then run `/neigemobs spawn ruins:warden`.

| Stage | How it works and what to check |
| --- | --- |
| Enter phase 2 | `set-target` picks the attacker. A guard spawns on either side. Both use `protect-parent`, so the boss remains protected after the first guard dies |
| Rally | The boss sends `rally` to `children`. Each wolf replies `ready` to `parent`. The boss replies `engage` to that message's `trigger`. A separate `ready` binding has a 60-tick cooldown, so two rapid replies raise maximum health just once |
| Guard death | Each wolf sends `avenge` to `owner` on `death`, raising the boss's maximum health by 2. `child-death` checks `child-count` after removing the child from the list. At zero, phase 4 begins and the boss gives chase |
| Timeout or restoration | Temporary guards are unsaved. Expiration and ordinary removal do not count as kills. `timer` and `load` advance phase 2 to phase 4 if no guards remain, so a reload or restoration cannot strand the encounter |

The recipient processes a `signal` on its own entity tick. A message carries only the sender's ID and the signal name. To receive a signal named `ready`, pair `trigger: signal` with `signal: ready`. The [spawner](spawning.md) event uses `trigger: ready`. Recipients must be accessible in the same world and region when selected. Each mob can queue 32 messages, and a chain allows eight hops. Give the encounter a fallback if a reply never arrives.

## Relationships, threat and credit

- **Parent and owner.** `parent` is the direct summoner. `children` selects its living direct children. For `owner` choose `none`, `caster`, `inherit` or `trigger`. Use `set-parent` to reassign a parent, and `set-owner` or `remove-owner` to change ownership separately. Combine [`follow-parent` and `parent-target`](ai-goals.md) to follow the parent and aim at its enemy.
- **Threat tables.** `threat: empty` starts fresh, `copy` takes a snapshot and `share` uses the same live table. In the pair example, the left wolf shares and the right wolf copies. Hitting the left wolf raises the boss's threat toward the attacker while the right wolf keeps its earlier score. Clearing a shared table affects every participant.
- **Targeting and rewards.** `threat` changes the caster's score for a target. `taunt` raises the target mob's threat toward the caster. `set-target` changes only the current target. Set `params.threat-use-damage-taken: false` to stop gaining threat from hits. Use `threat-decay-unreachable`, `threat-max-distance` and `threat-drop-ticks` for unreachable enemies. Each mob keeps its own damage contributions for [loot distribution](loot.md).
- **Summoning limits.** A tree allows 32 active descendants up to eight levels deep. Duration ranges from 1 to 1200 ticks. Removing a parent clears temporary summons. On Folia, cleanup can wait for a child's own scheduled task. See [Combat events](combat-events.md) for event timing.
