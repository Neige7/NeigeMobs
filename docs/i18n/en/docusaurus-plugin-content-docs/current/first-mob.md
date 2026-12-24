# Your first mob

Give a wolf 40 health and a warning that fires once. The first hit that brings it to 20 health or less switches it to phase two. Healing and crossing the threshold again will not repeat the warning. This single YAML file works without other examples or client mods.

## 1. Write the definition

Create `plugins/NeigeMobs/mobs/forest/scout.yml` on the backend. Save the complete example as UTF-8 and indent with spaces. You can move the file within `mobs/`. Saved entities use the stable ID `forest:scout`.

```yaml
# Stable ID for the forest wolf.
forest:scout:
  # Use vanilla wolf behavior.
  type: wolf
  # Starting attributes.
  params:
    # Start with 40 maximum health.
    max-health: 40
  # Bind a skill to the mob.
  skills:
    # Run after health loss.
    - trigger: hurt
      # Run two actions in order.
      type: sequence
      # Require both conditions.
      conditions:
        # Allow only the first phase.
        - type: phase
          # Check the phase number.
          params: {equals: 1}
        # Compare health before and after this hit.
        - type: health-crossing
          # Include a hit landing exactly at half health.
          params: {percent: 50, comparison: le}
      # Apply the actions in declaration order.
      actions:
        # Enter phase two first.
        - type: set-phase
          # Block later hits from passing the first condition.
          params: {phase: 2}
        # Notify players tracking the wolf.
        - type: warn
          # Display a warning above the action bar.
          params: {message: "Forest wolf entered phase two!"}
```

Each binding under `skills` needs an event. Here `hurt` observes health already lost. The `health-crossing` condition compares the percentages before and after the hit. The `phase` condition prevents repeats. To limit damage before the loss occurs, see [Combat events](combat-events.md).

## 2. Validate and apply

1. In the console, run `neigemobs describe condition health-crossing` to inspect the fields and units. Then run `neigemobs check`. Expect `status: passed` and record the `revision`.
2. Run `neigemobs reload` and wait for the final reply. Look for `applied: true` and an `active-revision` matching the previous step.
3. In an open area, run `/neigemobs spawn forest:scout` as a player with `neigemobs.spawn`. Success returns a UUID. The same command from the console returns `PLAYER_OR_PERMISSION_REQUIRED`.

If the ID has never been published, trying to spawn it immediately after `check` returns `UNKNOWN_MOB`. Run the reload after validating.

## 3. Check the threshold

The numbers below refer to actual health. Use nonlethal hits and account for armor, absorption and damage immunity frames.

| Health change | Expected result |
| --- | --- |
| 40 → 21 | Still above the threshold. No warning. |
| 21 → 20 | Exactly half health. Enter phase two and warn once. |
| 20 → 19 | Already below or at the threshold. No warning. |
| Heal to 30, then drop to 18 | Cross again, but the first phase condition fails. No warning. |

Spawn a new wolf to see the first trigger again. Reloading leaves the existing wolf in phase two. Ordinary vanilla wolves remain unaffected.

## 4. Reuse the skill

To share this behavior across mobs, move the `sequence`, conditions and actions into a definition under `skills/`. Keep `trigger: hurt` on the mob and reference the skill ID using `type: cast` and `params.skill`. Compare the [bundled sentry](../../../../../server-plugin/src/main/resources/mobs/sentry.yml) with its [shield skill](../../../../../server-plugin/src/main/resources/skills/last-stand.yml). Next, try the [recipes](recipes.md) to connect skills, variables and a spawner.
