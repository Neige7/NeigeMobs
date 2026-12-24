# Skills, cooldowns and auras

Give a guard a warning on injury, a 10-tick wind-up and two pulses of healing worth 2 health each, 20 ticks apart. The mob decides **when to react**. A reusable skill defines **how to recover**. The warnings work on vanilla clients.

## Bind and call a skill

Create `mobs/sentinel.yml` under `plugins/NeigeMobs/`. Put `trigger` and `type` at the same level in each binding. Use `params` for the action's own arguments. The default trigger is `hurt`.

```yaml
# The sentinel.
tutorial:sentinel:
  # Use an iron golem.
  type: iron-golem
  # Event bindings.
  skills:
    # Run after health loss.
    - trigger: hurt
      # Block this binding for 100 ticks on this sentinel.
      cooldown-ticks: 100
      # Call a named skill.
      type: cast
      # Reference the recovery skill.
      params: {skill: tutorial:mend}
```

Add `skills/mend.yml`. A named skill has one action at its root. Leave the event on the mob. Save both files before checking them.

```yaml
# Recovery skill shared by multiple mob types.
tutorial:mend:
  # Run the following actions in order.
  type: sequence
  # Warn first, then schedule the delay.
  actions:
    # Tell observers that healing is about to start.
    - type: warn
      # Warning text.
      params: {message: "Preparing to heal"}
    # Defer only the nested actions.
    - type: delay
      # Wait 10 ticks.
      params: {ticks: 10}
      # Start recovery when due.
      actions:
        # Apply an aura to the caster.
        - type: aura
          # Last 40 ticks and pulse every 20.
          params: {id: mend, tags: [recovery], duration: 40, interval: 20}
          # Announce installation immediately.
          on-start:
            # Start warning.
            - type: warn
              # Action bar text.
              params: {message: "Healing"}
          # Run once per pulse.
          actions:
            # Request normal healing.
            - type: heal
              # Two health per pulse.
              params: {amount: 2}
              # Heal the sentinel itself.
              selector: {type: caster}
          # Report expiry or dispel.
          on-end:
            # End warning.
            - type: warn
              # Action bar text.
              params: {message: "Healing ended"}
```

Run `/neigemobs check`. Once it passes, run `/neigemobs reload` and `/neigemobs spawn tutorial:sentinel`. Take more than 4 health off the guard without killing it. With no other healing or interference, the start message appears at tick 10 after the injury and healing lands at ticks 30 and 50. The end message follows on the next task tick. Another hit during cooldown should not create another aura.

## How actions compose

Bindings for one event run in declaration order. NeigeMobs checks `conditions`, attempts to start the binding cooldown, then executes the action. A cast that finds no targets can still consume its cooldown. A `cast` keeps the origin, trigger, selected entities and cast variables. See [conditions and targets](conditions-and-targets.md).

| Action | Children and execution |
| --- | --- |
| `sequence` | Process `actions` in order. A failed condition skips that action. |
| `first-match` | Run the first eligible child. An unconditional final child provides a fallback. |
| `choose` | Pick one eligible child. Set `weight` beside each child's `type`. It defaults to 1 and supports [Evaluators](state-and-variables.md#evaluator). Zero disables a child. All zeros execute no child. The legacy positive `params.weights` array remains supported. Use one format per choice. |
| `with-targets` | Select once. Run once for the group with `mode: all` or once per target with `each`. Children can reuse `selected`. |
| `cancel` | Stop remaining actions and bindings for this dispatch. Earlier effects remain. Cancel damage or healing with [`cancel-event`](combat-events.md). |

Loading checks named skill references, including [JS `ctx.cast`](javascript.md). It rejects cycles, chains over 64 references deep and event-specific nodes called from incompatible events. Each cast can process up to 1024 action nodes with a nesting depth limit of 128. Give repeated effects an explicit interval and stopping condition.

## Binding cooldowns, charges and shared cooldowns

- `cooldown-ticks` applies to one binding on one mob. For `timer`, put `interval` beside `trigger`. Both range from 1 to 1200 entity ticks. Timers do not catch up after inactivity.
- To share uses across bindings, change the named skill root to `type: charges` and add `params: {capacity: 2, recharge: 80}`. Keep `actions`. Each mob starts full and recovers one use every 80 ticks. Further use preserves progress. Capacity is 1–64 and recharge is 1–1200 ticks. An available skill spends a charge once its root conditions pass.
- Use `add-charges` with `skill` and `amount` to refill. Use `set-cooldown` with `skill` and `ticks` to lock a charged skill. Zero unlocks it without refilling it. Both actions require a selector for managed mobs. Omit `skill` in `set-cooldown` to set a shared cooldown. Each participating entry must check that shared `cooldown` equals 0 using `skill-state`.
- Use `skill-state` as a condition, filter or numeric input. For a named skill, `property` can read `charges`, `capacity`, `recharge` (ticks to the next charge) or `cooldown` (ticks until unlocked with a charge available). Only the shared cooldown is available without a skill ID.

## Delays, waits and cleanup

Siblings continue after `delay` or an unsatisfied `wait-until`. Put dependent work inside the corresponding branch. `wait-until` evaluates the `until` conditions immediately, then every `params.interval` ticks, default 1. It checks once more at `params.timeout`. Success runs `actions`, failure runs optional `on-timeout`. Waits, delays, aura intervals and durations use 1–1200 ticks.

Auras belong to the caster. `max-stacks` defaults to 1 and permits up to 8. Replacing the oldest layer at capacity skips its `on-end`. A temporary `speed-multiplier` modifier disappears with its layer. `on-start` sees the new layer immediately. A pulse due on the expiry tick still runs.

Choose either a case-sensitive `id` or a case-insensitive `tag` for `aura-stacks` and `dispel`. Tags can span IDs. `dispel` removes all matching layers on the caster by default and also accepts an entity selector and filters. `limit` removes 1–64 layers per target, oldest first. Dispel removes effects immediately and runs the end action once on the holder's next task tick with the original trigger.

Each mob can have up to 64 pending tasks. Deferred callbacks keep the event, origin and target UUIDs, revalidate entities and create fresh [cast variables](state-and-variables.md). If all previously selected targets are gone, the callback skips without replacing them. Unloading or a successful reload discards old tasks and cooldowns, restores full charges and skips old aura end actions. Failed checks or reloads leave active definitions intact.
