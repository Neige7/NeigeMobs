# State, variables and inputs

Use a `scope: mob` variable to track consecutive hits on one mob. To display the count, declare a named input on `warn`. Variables store values. Inputs read them when their node runs.

## Count hits with a 10-second timeout

Create `variables/streak.yml`. Each write restarts the 10-second window. The next hit after a longer gap starts a new count.

```yaml
# Independent counter per mob.
tutorial:streak:
  # Use an additive number.
  type: number
  # Owner and expiry.
  params:
    # Store on this mob.
    scope: mob
    # Forget on instance unload.
    lifetime: instance
    # Initial and expired value.
    default: 0
    # Expire ten seconds after a write.
    ttl: 10s
```

Add `mobs/counter.yml`. The first action writes the variable. The next reads it again. Place `inputs` beside `params`.

```yaml
# Guard that displays consecutive hits.
tutorial:counter:
  # Use an iron golem.
  type: iron-golem
  # Skill bindings.
  skills:
    # Count actual health loss.
    - trigger: hurt
      # Increment before displaying.
      type: sequence
      # Action list.
      actions:
        # Add a hit.
        - type: add-variable
          # Increment the declared number.
          params: {variable: tutorial:streak, value: 1}
        # Notify tracking players.
        - type: warn
          # Reference named inputs in braces.
          params: {message: "Hits {hits}, health {hp}"}
          # Values for this action.
          inputs:
            # Read the updated counter.
            hits: {type: variable, params: {variable: tutorial:streak}}
            # Read current health.
            hp: {type: metric, params: {property: health}}
```

Check and reload, then run `/neigemobs spawn tutorial:counter`. Cause two distinct health losses within 10 seconds. Expect counts of 1 and 2. Wait longer than 10 seconds and hit again for 1. A second guard starts at its own 1.

## Choose ownership and lifetime

The **64-character** variable ID limit includes the namespace and colon in `tutorial:streak`. Use lowercase letters, digits, underscores, dots and hyphens. The name part also permits slashes. `neigemobs:phase` is reserved. Change it with `set-phase`.

| `scope` | Owner used by native actions | Storage |
| --- | --- | --- |
| `cast` | One dispatch and its direct child skills. Delays and aura pulses get fresh contexts. | `instance` only |
| `mob` | The caster, up to 128 custom variables per mob. | Recoverable values use entity PDC |
| `player` | The player who triggered the event. Writes skip an absent player source. | MySQLSaferModified manages player locks and batched saves |
| `spawner` | Specify the spawner ID with `params.spawner`. | Local `variables.sqlite` |
| `world`, `server` | Caster's world or the current backend. | Local `variables.sqlite` |

`instance` ends with its owner instance, including player logout. `session` lasts for one backend boot and can survive a player leaving and returning to it. `persistent` survives restarts. Optional `ttl` accepts `ms`, `s`, `m` and `h`. Writes renew it. Reads and reloads do not. Expired values and values of a different declared type count as missing.

Only persistent player variables take `storage`. The default `local` isolates backends. `shared` requires the same database, lock domain and player UUID, with distinct stable backend `server-id` values. A new backend reads after acquiring the lock. Old handles expire on logout. Pending loads, save failures and lost locks cannot establish that a reward is unclaimed. See the [server API](server-api.md).

The player table's `name` combines a variable ID with `s/`, `l/` or `g/` for session, local persistent or shared persistent storage. New tables use `VARCHAR(66)`. Existing columns keep their width. Before renaming long IDs, back up worlds, databases and plugin files. Update declarations and references together and migrate saved keys you need. Old keys are never automatically truncated or remapped.

## Write, compare and remove

| `type` | Default | Actions and conditions |
| --- | --- | --- |
| `number` | `0` | `set-variable`, `add-variable` and `set-value`. Condition `variable` supports `eq/ne/lt/le/gt/ge`. |
| `text` | Empty string | `set-value`. Condition `variable-value` supports `eq/ne`. Quote numeric and boolean text. |
| `boolean` | `false` | `set-value`. Condition `variable-value` supports `eq/ne`. Leave booleans unquoted. |

Pass `params.variable` and `value` for writes. `remove-variable` needs only the ID and any required owner information. Text accepts up to 4096 UTF-16 code units and rejects NUL and unmatched surrogates. Missing or deleted keys on a valid owner read as `default`. Use `variable-set` to distinguish explicit 0, an empty string or `false` from an unset key. A missing owner entity yields `null` for the input.

## NeigeItems Evaluator {#evaluator}

To deal the mob's level plus two points of damage, add this entry to the mob's `skills` list.

```yaml
# Counterattack when hurt.
- trigger: hurt
  # Damage the trigger.
  type: damage
  # Inputs for this action.
  inputs:
    # A variable or attribute can supply the bonus instead.
    bonus:
      # Fixed bonus.
      type: literal
      # Bonus points.
      params: {value: 2}
  # Damage settings.
  params:
    # Use NI nodes to calculate the points.
    amount: "<fastcalc::<level>+<input-bonus>>"
  # Target the source of damage.
  selector: {type: trigger}
```

The equivalent script is `amount: "js: global.level + global.inputs.get('bonus')"`. NI's `level()` reads player level. Use `global.level` or `<level>` for mob level. Write fixed numbers directly. Dynamic values compile at load time and accept NI nodes, `js: ` expressions, conditional mappings and lists that return the first non-null result. Range and integer checks still apply at runtime.

| Field | Evaluation time |
| --- | --- |
| [Loot](loot.md) `weight`, `chance` and `amount` | After a confirmed death. Weights come first, only the selected entry checks chance, and only a successful roll computes the amount. |
| A [`choose`](skill-system.md) child's `weight` | After the child's conditions pass. Declare `inputs` on the child and use `weight: "<input-priority>"` to read an input named `priority`. The selected action reuses those values, so a random input rolls only once. |
| Numeric action parameters, `message`, boss bar `title`, and `value` in `set-value` and `variable-value` | When execution reaches the node. Targets share the action's values. For a calculation per target, use `with-targets` in `each` mode. |
| Numeric condition, filter and selector parameters | When testing or selecting. Filters evaluate per candidate. |
| An explicit `type: evaluator` input | Set `params.kind` to `number`, `text` or `boolean` and put the NI expression in `params.value`. Read it with `ctx.read`, `compare-inputs` or a text template. |

Skills expose `<level>`, `<phase>`, `<event>`, `<caster>`, `<healthBefore>`, `<healthAfter>` and `<maxHealth>`. Where available they also expose `<trigger>`, `<candidate>`, `<selected>`, `<signalName>` and `<eventAmount>`. Entity values are UUIDs. The first entity in the parent selection supplies `selected`. Filters use the candidate and other skill nodes use the trigger for `player`. Only a player accessible from the current region is bound.

Base mob settings, AI goal parameters, spawner indexes, IDs and references, trigger intervals, binding cooldowns and charge pools stay static. The compiler also checks `cuboid`, `origin-location` and `predict-ticks` at load time. Plain `{name}` templates substitute once. Use `<input-name>` or `global.inputs.get('name')` in dynamic messages. Prefix literal node text with `raw: `.

**Only load trusted configurations.** NI Evaluators can call scripts with full server privileges. The check report lists field locations under `full-java-access`, including Evaluators used as inputs. [JS nodes](javascript.md) still default to `mode: api`. Offline checks mark fields that need NI as `unverified`. Previews never execute these expressions. Run `/neigemobs check` on the target server and test the actual result.

## Input reference

Each node accepts up to 32 inputs. Names start with a lowercase letter, can include digits and hyphens and allow up to 32 characters. `constructor` is reserved. Declaring `inputs` enables checks for `{name}` references on `warn`, `set-name` and `set-stance`. Missing values render as empty strings. Substitution runs once and must produce nonblank single-line text up to 256 UTF-16 units. `set-stance` renders once per group. Use `with-targets` in `each` mode for separate values.

| Node | Main options and results |
| --- | --- |
| `literal`, `random` | Use `value` for constants. Random `kind` accepts `integer`, `decimal` or `uuid`. Set `min` and `max` for numbers. Integers include both ends, decimals exclude the upper end. UUIDs omit the range. |
| `metric`, `state`, `text` | Pick [entity numbers, booleans or text](conditions-and-targets.md) by `property`, such as `health`, `visible` or `name`. `text` also reads `stance`, `last-signal`, `spawner` and `spawn-reason`. |
| `variable` | Read a scalar or phase by `variable`. Mob and player inputs use `subject` for ownership. Specify `subject: trigger` to read the triggering player. |
| `attribute`, `equipment`, `enchantment-level` | `attribute` uses `name` for the final value or `base: true` for the base. Equipment reads `material/amount/item-id` by slot. Enchantments use one slot or the sum over six. |
| `skill-state`, `aura-stacks` | Read [charges, cooldowns or aura stacks](skill-system.md). |
| `event-amount`, `event-cancelled` | Read amounts, entry snapshots and cancellation [during resolution](combat-events.md). |
| `context` | Set `property` to `event`, `signal`, `target-count`, `threat-count`, `phase`, `level`, `origin-x/y/z`, `origin-world` or `epoch-seconds`. World is a UUID. |

Use `compare-inputs` in conditions or filters. `inputs.left` and `inputs.right` must match in type. `params.comparison` accepts `eq/ne`, plus `lt/le/gt/ge` for numbers and case-sensitive text. `contains` tests whether the left string contains the right substring. Missing values fail even `ne`. `empty` and `not-empty` take only left text. Missing and empty strings count as empty, spaces count as nonempty. [Scripts](javascript.md) read their own declared inputs using `ctx.read("hits")`.

Numeric phase, text stance and last signal are independent. Stance starts as `default`. A valid signal updates the last signal when dequeued, before conditions run, even without a matching binding. `context` property `signal` denotes the current event's signal. Use `match` for exact stored stance or last signal checks. The `last-signal` condition uses `params.pattern` for a full-string regular expression up to 128 characters.
