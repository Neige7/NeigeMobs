# JavaScript conditions, selectors and skills

Use `type: js` in any [skill](skill-system.md) action, condition, selector or filter slot and put the script in `params.content`. The default `mode: api` uses server-side Nashorn with a `ctx` snapshot for this call. Write simple expressions directly. Wrap `const` or `let` declarations in a no-argument immediately invoked function.

## Counter the first hit that crosses half health

Create `mobs/retaliator.yml`. The condition checks the health crossing. The selector picks the top threat or falls back to the trigger. The filter keeps players only. The final script changes phase and delegates damage to a native skill.

```yaml
# Counterattacking guard.
tutorial:retaliator:
  # Use an iron golem.
  type: iron-golem
  # Set maximum health to 100.
  params: {max-health: 100}
  # Bind to health loss.
  skills:
    # Evaluate after damage.
    - trigger: hurt
      # Pass the selection to the child skill.
      type: with-targets
      # Script condition.
      conditions:
        # Return a boolean.
        - type: js
          # Declare the input.
          inputs:
            # Read the phase.
            stage: {type: context, params: {property: phase}}
          # Condition arguments.
          params:
            # Cross from above half to half or below.
            content: |-
              (function() {
                const half = ctx.maxHealth / 2;
                return ctx.read("stage") === 1 && ctx.healthBefore > half && ctx.healthAfter <= half;
              })()
      # Pick one target.
      selector:
        # Return an ID array from a script selector.
        type: js
        # Prefer the highest threat when present.
        params: {content: "[ctx.highestThreat || ctx.trigger]"}
      # Filter the returned entity.
      filters:
        # Check each candidate.
        - type: js
          # Keep players and exclude the caster.
          params: {content: "ctx.isPlayer && ctx.target !== ctx.caster"}
      # Run only with a valid target.
      actions:
        # Only an action can submit commands.
        - type: js
          # Action arguments.
          params:
            # Order determines the phase seen by the child skill.
            content: |-
              (function() {
                ctx.setPhase(2);
                ctx.cast("tutorial:counterattack");
              })()
```

Create `skills/counterattack.yml`. Its `selected` selector reuses the outer selection.

```yaml
# Reusable counterattack.
tutorial:counterattack:
  # Deal damage through normal combat.
  type: damage
  # Four base damage.
  params: {amount: 4}
  # Require the new phase.
  conditions:
    # Phase two.
    - {type: phase, params: {equals: 2}}
  # Reuse the selected player.
  selector: {type: selected}
```

Run `/neigemobs check`, reload on success and use `/neigemobs spawn tutorial:retaliator`. Have one Survival player take the guard from above 50 to 50 or below without killing it. Expect one counterattack with 4 base damage. Armor and [combat resolution](combat-events.md) affect actual loss. Further hits should not repeat it. If the top threat is a non-player, the filter rejects it and the phase stays unchanged.

## Return values by node

| Slot | Return contract |
| --- | --- |
| `conditions` | Return a boolean. Only `true` passes. A numeric 1 is invalid. |
| `filters` | Return a boolean per candidate. `ctx.target` is its UUID and `ctx.isPlayer` indicates a player. |
| Entity `selector` | Return up to 128 UUIDs, for example `[ctx.trigger]`, `ctx.children` or `ctx.targets`. Nulls are skipped and duplicates removed in order. IDs are rechecked before use. |
| Position `selector` | Return `ctx.origin` or `ctx.offset(0, 1, 0)`. Use the same world and stay within 32 blocks per axis of the origin. |
| Action | Submit commands via `ctx` and return `undefined`. An immediately invoked function without a return value suffices. |

## Read the snapshot

- `ctx.caster`, `ctx.trigger`, `ctx.currentTarget`, `ctx.highestThreat`, `ctx.parent` and `ctx.owner` provide UUID strings or null. `ctx.children` is an array of direct child UUIDs. `ctx.origin` holds three coordinates. Entity commands accept only UUIDs belonging to this context.
- `ctx.event` and `ctx.signalName` identify the event and signal. `ctx.healthBefore`, `ctx.healthAfter`, `ctx.maxHealth`, `ctx.phase` and `ctx.level` provide health snapshots, phase and level. During resolution, conditions can read `ctx.eventAmount` and `ctx.damageCause`. Use native resolution actions for damage edits.
- In [`with-targets`](conditions-and-targets.md), `ctx.targets` holds valid UUIDs, `ctx.selected` holds the first one and `ctx.targetCount` is their count. Defaults are an empty array, `null` and 0. `ctx.trigger` still refers to the original source.
- `ctx.read("stage")` requires a literal [input](state-and-variables.md) name declared on this node. Repeated reads in the same call agree, including random inputs. Use strict equality to distinguish `false`, 0, empty text and `null`. For spawn-time fields such as `ctx.players` and `ctx.spawnLevel` see [spawning](spawning.md).

## Submit commands

| Call | Effect |
| --- | --- |
| `ctx.cast("tutorial:counterattack")` | Call a compiled skill in this cast. Requires exactly one namespaced string literal. |
| `ctx.setPhase(n)`, `ctx.setLevel(n)` | Change phase or level. Phase is a positive integer. Level is positive. |
| `ctx.damage(id,n)`, `ctx.heal(id,n)` | Deal damage or heal the given entity by a positive amount. |
| `ctx.addThreat(id,n)`, `ctx.setTarget(id)`, `ctx.signal(id,name)` | Adjust threat, set pursuit or send a named signal. Null targets are skipped. |
| `ctx.setValue(key,value)`, `ctx.removeVariable(key)` | Write a declared scalar or remove it. Numbers also accept `ctx.setVariable(key,n)` and `ctx.addVariable(key,n)`. Use native actions with `spawner` for spawner variables. |
| `ctx.particle(...)`, `ctx.sound(...)` | Send [vanilla particles and sounds](client-effects.md). |
| `ctx.cancel()` | Stop remaining commands and actions. Earlier effects remain. |

After the script finishes, NeigeMobs validates the whole batch and applies it in order. Reads in the same script still see its initial snapshot. A later native skill can see earlier writes. The limit is 64 commands per call. Exceptions or failed batch validation discard the batch. Execution has no transactional rollback.

Only default-mode actions can use `ctx.cast`. Choose skills with separate literal calls in each branch. Concatenated IDs, variables, extra targets and calls in conditions or filters are rejected. Loading checks every branch for references, cycles, depth, event and `selected` scope. Child skills share the cast budget. A child `cancel` also stops later commands.

## Syntax and troubleshooting

Default mode supports `if`, `return`, conditional expressions, arrays and `Math.abs/floor/ceil/round/min/max/sqrt/sin/cos`. Avoid loops, dynamic properties, additional functions, arrow functions and arbitrary globals. Limits are 8192 characters, 512 syntax nodes and 48 nesting levels. Functions are reused with their definitions. Each invocation gets fresh snapshots and commands.

Run `/neigemobs describe action js` for local signatures. For `JS_INPUT` check input names, for `JS_CAST` check the call form and for `JS_RESULT` check return types, targets and arguments. `JS_BUSY` means no engine is available. Configuration checks compile scripts without executing them. Full `mode: java` grants JVM access and requires trusted configuration and correct Folia thread ownership. Offline previews skip it. For plugins see the [server API](server-api.md).
