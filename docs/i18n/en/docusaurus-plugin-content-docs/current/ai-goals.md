# AI goals and targeting

A hunting dog needs to pick an enemy, move toward it and attack once it gets close. `chase`, `look` and `melee` all use the current attack target. With just those three goals, the dog may stand still indefinitely.

## Make a hound retaliate only when attacked

Save this in `plugins/NeigeMobs/mobs/hound.yml`. Put `ai` alongside `type`, `params` and `skills`. Omit it to keep vanilla goals, use `append` to add behavior or use `replace` to take over vanilla targeting and behavior goals. Both modes require a `goals` list of up to 32 entries.

```yaml
guide:hound: # A defensive hound.
  type: wolf # Use wolf navigation.
  ai: # Targeting and behavior.
    type: replace # Replace vanilla goals.
    goals: # Give each goal a separate job.
      - type: highest-threat # Pick the highest threat.
        params: # Search settings.
          priority: 0 # Give threat first priority.
          radius: 16 # Search within 16 blocks.
      - type: look # Look at the target.
      - type: chase # Pursue the target.
        params: # Movement settings.
          speed: 1.1 # Navigation speed multiplier.
          stop-distance: 1.5 # Stop within melee range.
      - type: melee # Make a melee attack.
        params: # Attack settings.
          reach: 2 # Check line of sight within two blocks.
          interval: 20 # Wait at least 20 ticks between attacks.
          amount: 3 # Damage before mitigation.
```

Check and reload, then run `/neigemobs spawn guide:hound` on flat terrain. In survival mode, walk within 10 blocks. The hound should stay neutral. Hit it lightly and back away. It should turn, chase and deal damage only when close enough. For an aggressive hound, add `nearest-player` to `goals` with `params.priority` set to 3 so threat still takes precedence.

## Combine goals by purpose

| Purpose | Goals | Key settings |
| --- | --- | --- |
| Find the closest target | `nearest-player`, `nearest-monster`, `nearest-living` | `radius` defaults to 16 blocks. `must-see` is on by default. Enabling `must-reach` adds a rough horizontal path endpoint check that cannot guarantee access to a raised platform |
| Target by faction | `nearest-other-faction`, `nearest-specific-faction` and their `-monsters` variants | Set the mob's `params.faction` and the specific goal's `params.name`. Custom targeting skips allies. Filter direct damage separately |
| Retaliate or assist | `hurt-by-target`, `highest-threat`, `parent-target`, `owner-target`, `parent-hurt-by`, `owner-hurt-by` | To switch under `highest-threat`, the challenger must beat the current score times `switch-ratio`, which defaults to 1. See [Multi-phase bosses](bosses.md) for relationships |
| Follow or patrol | `follow-parent`, `follow-owner`, `go-to-spawn`, `go-to-location`, `follow-path`, `patrol`, `random-stroll` | Followers stop within 3 blocks by default. Patrol `points` use absolute world coordinates. After restoration, `go-to-spawn` uses the saved position |
| Retreat | `flee`, `flee-nearby` | The first avoids the attack target. The second searches independently for visible threats. Set `stop-distance` at least as high as the trigger `distance` |
| Look around | `look`, `look-at-player`, `random-look` | `look-at-player` watches a visible player within 5 blocks by default, including creative players. It leaves the attack target unchanged |
| Customize behavior | `behavior`, `do-nothing`, `extension` | Reserve control to cast conditionally, block another behavior temporarily or run a [Java extension](server-api.md) |

## Troubleshooting a goal

- **Check control and priority.** `priority` ranges from 0 to 255 and defaults to 5. Lower numbers win. Goals in the same selector compete for the same control. Give chase a lower number than patrol because both need movement. `interval` is a minimum of 1–1200 active ticks. Missed ticks do not accumulate during inactivity.
- **Check eligibility and candidates separately.** `conditions` decide whether a goal can start or continue. `nearest-*`, `flee-nearby` and `look-at-player` can also apply [`filters`](conditions-and-targets.md) to each candidate. Automatic attacks skip creative and spectator players and respect vanilla attack restrictions. Folia limits access to valid entities in the local region.
- **Choose a callback.** Supply at least one of `on-start`, `actions` or `on-stop` for `behavior`. They run on entry, periodically and on normal exit or interruption, respectively. `control: none` allows independent casts. A successful reload reinstalls goals on the next entity tick. Old `on-stop` callbacks may never run.
- **Check the species and terrain.** `replace` with `goals: []` removes vanilla goals. Species-specific Brain behavior, dragon phases and other plugins can still act. In `params.path-costs`, −1 blocks travel and values from 0 to 1024 make terrain increasingly undesirable. Confirm pursuit on level ground before adapting the [patrol route](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/scout.yml) to your map.

For a warning followed by pursuit and a phase change, see the [hunter](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/hunter.yml). For candidate health checks, see the [watchdog](https://github.com/Neige7/NeigeMobs/blob/main/examples/ai/mobs/watchdog.yml) and [JavaScript](javascript.md).
