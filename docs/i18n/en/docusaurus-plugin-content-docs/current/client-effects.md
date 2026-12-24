# Warnings, particles and optional client effects

The server determines combat, phases, threat and loot. Vanilla players and users of NeigeMobs or NeigeEngine can fight together. Start with a vanilla warning for important mechanics and add models and animations as needed.

| Player setup | Capabilities |
| --- | --- |
| Vanilla client | Vanilla entity, action bar warnings, boss bars, vanilla particles and sound effects. |
| NeigeMobs client | Also receives logical type, phase and latest warning state by entity UUID for client features to read. |
| NeigeEngine server and client | Per-observer models and animations with matching resources. Works independently of the NeigeMobs client. |
| Both installed | State synchronization and model display work independently. |

Enhanced clients use NeoForge for 26.3 and Forge for 1.20.1. Follow the [installation guide](getting-started.md) for matching server and client components.

## Change models with the phase

Save as `mobs/beacon.yml`. This example uses NeigeEngine's `crystal` and `guardian` example presets and the latter's `spin` clip. Confirm they exist in your resources or substitute your own presets. For vanilla warnings alone you can remove `model`, `phase-models` and the `animate` action.

```yaml
# Guard with two appearances.
tutorial:beacon:
  # Keep an iron golem on the server.
  type: iron-golem
  # Default preset and phase overrides.
  params:
    # Initial appearance.
    model: crystal
    # Match positive phase numbers as strings.
    phase-models:
      # Phase two model.
      '2': guardian
  # Respond to health loss.
  skills:
    # Check the first injury.
    - trigger: hurt
      # Run in order.
      type: sequence
      # Transition from phase one only.
      conditions:
        # Read the phase.
        - {type: phase, params: {equals: 1}}
      # Change the model before requesting animation.
      actions:
        # Change the server phase.
        - type: set-phase
          # Enter phase two.
          params: {phase: 2}
        # Notify all tracking players.
        - type: warn
          # Display a single line.
          params: {message: "The guard has awakened"}
        # Play a clip on the new model.
        - type: animate
          # Clip name in the model.
          params: {clip: spin}
```

Run `/neigemobs check` and `/neigemobs reload`, then spawn with `/neigemobs spawn tutorial:beacon`. Have two observers stand nearby, one vanilla and one with the engine and matching resources. Confirm the latter sees a crystal, then cause actual health loss. Both should see a warning. The vanilla observer keeps the iron golem while the other sees the guard and its animation. Leave tracking range and return. The phase remains two and old warnings and one-shot clips do not replay.

`warn.params.message` takes nonblank single-line text up to 256 UTF-16 units and supports [named inputs](state-and-variables.md). Identical warnings may repeat. `animate.params.clip` allows 128 units and skips observers without the model. Models are managed per observer session. A phase without an override uses the default model. Missing resources or engine support prevent the replacement from appearing.

## Send particles and sounds to the attacker only

Append this entry to the previous `skills` list, aligned with `- trigger: hurt`. Each injury selects the player attacker, then sends effects one block above the guard's cast origin. Other observers receive none of these private effects even if they are closer.

```yaml
# Every actual health loss.
- trigger: hurt
  # Restrict the audience.
  type: with-targets
  # Select the damage source.
  selector: {type: trigger}
  # Keep players only.
  filters:
    # Check entity type.
    - type: player
  # Send only to the selected player.
  actions:
    # Use the default script API.
    - type: js
      # Script arguments.
      params:
        # Play vanilla effects one block higher.
        content: |-
          (function() {
            const point = ctx.offset(0, 1, 0);
            ctx.particle("minecraft:happy_villager", point, 8, 0.25, 0.1, 0);
            ctx.sound("minecraft:block.amethyst_block.hit", point, 0.5, 1.25);
          })()
```

- `ctx.particle(id, point, count, horizontal, vertical, speed)` takes up to four optional trailing arguments. Count is an integer from 1 to 128, default 1. Horizontal and vertical spreads are 0–32 blocks each. Speed is 0–4. Spreads and speed default to 0. Only vanilla particles without extra data are supported.
- `ctx.sound(id, point, volume, pitch)` plays an existing vanilla nonmusical sound effect on the master channel. Volume ranges from 0 to 4 and pitch from 0.5 to 2. Both default to 1. Both methods require a valid `minecraft:` key on the current server.
- `point` accepts `ctx.origin`, `ctx.offset(x,y,z)` or an array of three finite coordinates, within 32 blocks per axis of the origin. The default audience is tracking players. A [selection](conditions-and-targets.md) restricts delivery to valid selected players. Non-player and invalid selections never trigger a broadcast. Client settings and distance attenuation still apply.

## Compare two players' views

![Both views show green particles beside the same cow. Only the left view shows hearts above it.](../../../../images/particle-audience.png)

Both players are tracking the same cow. The sender of the signal is on the left and the observer is on the right. Both see green particles beside the cow. Only the sender selected by `trigger` sees hearts.

To reproduce the same audience split with the injury event above, change the selected player's particle key to `minecraft:heart` and set `point` to `ctx.offset(0, 1.85, 0)`. Add this binding to the same mob's `skills` alongside `with-targets` so every tracking player receives the green particles.

```yaml
# Send a public cue for the same injury.
- trigger: hurt
  # Run outside the selected group.
  type: js
  # Public particle settings.
  params:
    # Place green particles two blocks east, clear of the hearts.
    content: 'ctx.particle("minecraft:happy_villager", ctx.offset(2, 1, 0), 2)'
```

Have the players take turns attacking. Each hit must reduce the mob's health. Hearts should switch to the current attacker while green particles remain visible to both. Coordinates move the effect. The selection in scope determines who receives it.

## Boss bars and diagnostics

Use `bar-create` with `params.id` and `title` to create a boss bar on this instance. Reusing the ID replaces it. `progress` ranges from 0 to 1. `bar-set` updates explicit fields only, so set progress yourself. `bar-remove` removes by ID. Audience checks cover local players within 32 blocks immediately on creation or update, then every 5 entity ticks. Bind `spawn-or-load` to recreate bars after restoration.

Run `/neigemobs status` as an authorized player. `neige-engine` reports server engine availability. `client-ready` indicates a NeigeMobs greeting for this player and `views-ready` indicates state table support. None proves that a model rendered. Check the warning first, then the model preset, resource session and clip name. Resources that offline checks cannot verify are marked `unverified`. Keep damage, reward and permission decisions independent of client reports.
