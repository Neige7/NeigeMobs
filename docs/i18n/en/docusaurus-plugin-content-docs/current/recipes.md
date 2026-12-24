# Recipe for calling reinforcements on the second hit

When a lookout takes its second damaging hit, it warns nearby observers and requests one helper. The spawner enforces its own capacity and death cooldown. When the helper dies, a shared table rolls for extra experience. This recipe works on both Minecraft versions.

All five paths are relative to `plugins/NeigeMobs/`. Save all five files before checking them because they reference one another. If any `grove:` IDs already exist, rename both the definitions and their references.

## Save the five definitions

### 1. `variables/lookout.yml`

```yaml
# Count hits on each lookout independently.
grove:hits:
  # Store a number.
  type: number
  # Set the owner and lifetime.
  params:
    # Keep the value on the mob.
    scope: mob
    # Reset when this instance unloads.
    lifetime: instance
    # Read zero before the first write.
    default: 0
```

Each lookout starts at zero with `instance` lifetime. To keep the count through a chunk unload during the current server run, use `session`. For persistence across restarts, use `persistent`. See [State and variables](state-and-variables.md).

### 2. `mobs/lookout.yml`

```yaml
# Manually spawned lookout.
grove:lookout:
  # Use a wolf.
  type: wolf
  # Starting attributes.
  params:
    # Leave room for multiple hits.
    max-health: 60
  # Handle health loss.
  skills:
    # Count successful hits.
    - trigger: hurt
      # Use the default script API.
      type: js
      # Declare inputs.
      inputs:
        # Read the count before this action.
        hits: {type: variable, params: {variable: grove:hits}}
      # Script parameters.
      params:
        # Queue the increment and call for help on the second hit.
        content: |-
          (function() {
            const before = ctx.read("hits");
            ctx.addVariable("grove:hits", 1);
            if (before === 1) ctx.cast("grove:alarm");
          })()

# The reinforcement never calls for more help.
grove:helper:
  # Use another wolf.
  type: wolf
  # Set death rewards.
  params:
    # Roll after confirmed death.
    drops:
      # Reference a shared table.
      - type: table
        # Shared table ID.
        params: {table: grove:supplies}
```

[Default JS](javascript.md) reads an input snapshot before submitting the batch of commands. On the second hit, `before` is 1. Write the full skill ID as a literal when reusing the skill in another script. Conditions and filters return booleans only.

### 3. `skills/alarm.yml`

```yaml
# Reusable reinforcement skill.
grove:alarm:
  # Execute in order.
  type: sequence
  # Notify before requesting.
  actions:
    # Warn players tracking the lookout.
    - type: warn
      # Announce only the request.
      params: {message: "The lookout calls for help!"}
    # Request one batch from the point.
    - type: activate-spawner
      # Spawner ID.
      params: {spawner: grove:gate}
```

The warning confirms the skill ran. A disabled spawner, full capacity or a cooldown can still block the request. Inspect the spawner to see the outcome.

### 4. `spawners/gate.yml`

```yaml
# Fixed reinforcement point.
grove:gate:
  # Use a single position.
  type: fixed
  # Position and limits.
  params:
    # Spawn only the helper.
    mob: grove:helper
    # Replace with the actual world name.
    world: world
    # Set X to the center of the destination block.
    x: 0.5
    # Feet height with a solid block below.
    y: 64
    # Set Z to the center of the destination block.
    z: 0.5
    # Check the disabled case before enabling.
    active: false
    # Wait for an explicit request.
    activation: manual
    # Allow one occupant.
    capacity: 1
    # Wait thirty seconds after confirmed death.
    cooldown: 30s
```

Choose an open, loaded location near the lookout with headroom. On Folia, keep the spawner and the lookout in the same region. The `activation: manual` setting still requires explicit requests after you enable `active`. See [Spawning](spawning.md).

### 5. `drop-tables/supplies.yml`

```yaml
# Share this table across mobs.
grove:supplies:
  # Pick one entry.
  type: weighted
  # Weight the choices.
  params:
    # Each entry carries its weight.
    drops:
      # Add public experience.
      - type: experience
        # Three shares for experience.
        weight: 3
        # Keep vanilla experience and add two points.
        params: {amount: 2}
      # Add nothing and do not reroll.
      - type: nothing
        # One share for an empty roll.
        weight: 1
```

Each confirmed death has a 75% chance of adding two experience points and a 25% chance of no extra reward. Set the empty entry's `weight` to 0 temporarily to verify that each death adds two points. To drop items, first define them in NeigeItems and reference them in [Loot](loot.md).

## Verify each branch

1. Run `/neigemobs check` and `/neigemobs reload`. Near the point, run `/neigemobs spawn grove:lookout`. Let each hit deal damage before trying another. Expect no warning on the first hit, one warning on the second and no helper while the point is disabled. Run `/neigemobs spawner grove:gate` and confirm `active: false`.
2. Set `active` to `true`, check, reload and **spawn a new lookout**. One helper should appear on its second hit. A third hit makes no further request. The helper keeps vanilla wolf behavior. See [Bosses and guards](bosses.md) if you want the helper to focus on the lookout’s target.
3. While the helper is alive, use another new lookout to request help and check that `last` reports `CAPACITY`. After the helper dies, requests during the cooldown should report `COOLDOWN`. Make a fresh request after the cooldown expires. Rejected requests are never replayed.
4. To disable the point, set `active: false`, check and reload. Existing helpers remain in the world. See [Troubleshooting](troubleshooting.md) for common issues.
