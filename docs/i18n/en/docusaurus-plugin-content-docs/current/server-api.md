# NeigeMobs server API

An add-on can look up a mob from a Bukkit entity, request a spawn or register a condition for YAML. For branches that combine existing conditions and skills, start with `ctx.read` and `ctx.cast` in [JavaScript](javascript.md).

Declare `depend: [NeigeMobs]` in the add-on's `plugin.yml`. Use `compileOnly` for the matching Paper API, NeigeMobs server JAR and the Gson types you use. Leave those dependencies out of your JAR. If you support Folia, adapt and verify region scheduling before declaring `folia-supported: true`. See [platform compatibility](compatibility-1201.md) for Java and Minecraft versions.

## Unified API in 1.3.0

After enable, call `NeigeMobsPlugin.getInstance().getApi()` to obtain `pers.neige.mobs.api.NeigeMobsApi`. Event listeners also need NeigeItems as a `compileOnly` dependency. Declare `depend: [NeigeMobs, NeigeItems]` at runtime. The previous `getMobs()` service is still available.

| Task | API |
| --- | --- |
| Active definitions | `revision()`, `mobIds()`, `skillIds()`, `castableSkillIds()`, `spawnerIds()`, `dropTableIds()`, `variableIds()`. Refresh these read-only snapshots after a successful reload. Throws `NO_ACTIVE_DEFINITIONS` if nothing has loaded |
| Local operations | `find(entity)`, `isMob(entity)`, `spawn(type, at)`, `spawn(type, at, level)`. Lookup and spawn can return null. Check that the destination chunk is loaded |
| Scheduling by UUID | `activeIds()` and `activeIds(type)` copy the active UUID index, including registering instances and excluding pending clears. `runIfReady(plugin, uuid, action)` reports scheduling acceptance. It skips unavailable, dead or unready mobs at execution and never loads chunks |
| Skills and signals | `cast(entity, skillId, triggerUuid)` runs locally. `signal(entity, name, senderUuid)` reports queue acceptance. Both allow a null third argument |
| Services | `mobs()`, `spawners()`, `variables()`, `hasClient(player)`, `reload()` and the three `kill` methods below |

Direct casts use the `api` context. Only skills in `castableSkillIds()` can run directly. Validation follows nested references and rejects skills requiring a synchronous damage event, imminent death or an enclosing selection. Unknown or incompatible skills, reentry on a busy caster, failed root conditions, cancellation and insufficient root charges return `false`. A `true` result indicates invocation. Check hits and delayed effects separately. To act again from a listener, schedule a later entity tick. Check caller permissions first.

```java
var api = NeigeMobsPlugin.getInstance().getApi();
api.runIfReady(this, uuid, mob -> {
    if (mob.getSnapshot().getType().equals("ruins:sentry")) {
        mob.signal("rally", null);
    }
});
```

## Bukkit events

Each concrete event in `pers.neige.mobs.event` has its own `HandlerList`. Implement `Listener` and call `getServer().getPluginManager().registerEvents(this, this)` in `onEnable`. Classes implementing `MobEvent` expose `getInstance()`, `getEntity()`, `getMobId()` and `getUuid()`. Access live entities only on the owning thread. Pass UUIDs across regions. Use `getSnapshot()` on removal and settlement. Regions can call listeners concurrently. Avoid blocking, synchronous database work and recursive calls to the same operation.

These handlers cap the sentry's spawn level and log a committed death. Import `org.bukkit.event.EventHandler` and the two concrete event classes.

```java
@EventHandler(ignoreCancelled = true)
public void onSpawn(NeigeMobSpawnEvent event) {
    if (!event.getMobId().equals("ruins:sentry")) return;
    if (event.getLevel() > 10) event.setLevel(10);
}

@EventHandler
public void onSettled(NeigeMobDeathSettledEvent event) {
    if (!event.getSnapshot().getType().equals("ruins:sentry")) return;
    getLogger().info("Settled " + event.getOperationId());
}
```

### Spawning, combat and settlement

| Event | Timing and controls |
| --- | --- |
| `NeigeMobSpawnEvent` | Before creation. Cancel or set a positive level. Location is a copy. Reasons are `DIRECT`, `SUMMON`, `SPAWNER`, `NATURAL` and `ENCOUNTER`. Read `getSpawnerId()` when present. Cancellation releases the reservation |
| `NeigeMobSpawnedEvent`, `NeigeMobLoadEvent` | First active tick after successful registration for a birth or a restore, including reuse of the same Java object. A mob leaving before that tick may never signal activation |
| `NeigeMobRemoveEvent` | Leaving the world for `UNLOAD`, `DESPAWN`, `CLEAR` or `DEATH`. Do not issue rewards here |
| `NeigeMobInteractEvent`, `NeigeMobTargetChangeEvent` | Cancel main-hand interaction or observe an accepted target change. A cleared target has a null UUID |
| `NeigeMobAttackEvent`, `NeigeMobDamageEvent`, `NeigeMobHealEvent` | Attacker first, then victim. Healing is separate. Each runs before its corresponding YAML interception. Use `setAmount` to adjust the base amount or cancel the original event. Later listeners may still modify it |
| `NeigeMobHurtEvent`, `NeigeMobKillEvent` | Actual health change on survival, or a kill from the attacker's perspective with victim UUID and player flag |
| `NeigeMobDyingEvent` | Death reserved. Before `dying`, request revival with `setReviveHealth` and `setCancelled(true)`. Defaults to 1 point, capped at max health |
| `NeigeMobDeathEvent` | Vanilla death confirmed with lethal contribution included. Read `getKillerId()`, `getContributions()` and `getOperationId()`. Cannot be cancelled |
| `NeigeMobLootEvent` | Once per allocated NM reward. Cancel that reward or adjust item count (1–64) or experience (1–32767). Experience has a null `getItemId()`. Public drops have a null `getRecipientId()`. Vanilla drops are unaffected |
| `NeigeMobDeathSettledEvent` | After successful ledger commit on the death location's owner, before NM drops. Contains the snapshot, operation UUID, contributions, spawner and coordinates. Also fires when no extra loot is configured |
| `NeigeMobSpawnerCooldownEvent` | Global notification after a committed spawner cooldown. The requested deadline is in epoch milliseconds. Other deaths can extend it |

**Issue rewards requiring a committed death only from `NeigeMobDeathSettledEvent`.** Deduplicate by operation UUID. Avoid duplicating payments in vanilla death, confirmed death or removal listeners. Successful revivals and administrative clears skip settlement. Shutdown or an unavailable region can prevent notification after a commit. There is no replay on restart. Confirm item delivery and external writes separately. See [crash recovery](upgrading.md).

### Skills, state and administration

| Event | Timing and controls |
| --- | --- |
| `NeigeMobSignalEvent`, `NeigeMobTriggerEvent` | Cancel signal receipt at dequeue. The trigger event fires once per dispatch with a matching YAML binding. Cancelling skips the bindings and leaves the game action intact |
| `NeigeMobSkillCastEvent`, `NeigeMobSkillCastEndEvent` | Named Java, YAML and JS casts can be cancelled after root conditions pass. End signals normal return. Outer actions and their cooldowns remain in effect. Delayed effects can continue |
| `NeigeMobSkillTargetEvent` | After an action selects entities, call `exclude(uuid)` or cancel the batch. Listeners cannot introduce foreign targets. Condition counts and position selections bypass this event |
| `NeigeMobProjectileHitEvent`, `NeigeMobSkillHitEvent` | Cancel a skill projectile's impact after immunity checks, or observe confirmed direct skill and projectile hits |
| `NeigeMobAuraEvent` | Per-layer `START` and `STOP`, including replacement, expiry, dispel and cleanup |
| `NeigeMobPhaseChangeEvent`, `NeigeMobLevelChangeEvent`, `NeigeMobThreatChangeEvent` | After saving phase or level, or changing a target score. Shared scores notify on the initiating mob only. Capacity eviction and whole-table replacements skip individual notifications |
| `NeigeMobVariableChangeEvent`, `NeigeMobsVariableChangeEvent` | The first covers mobs, the second players, worlds, spawners and server scope. In-memory transitions run on the writer thread. Null means absent. Equal values, failed conditional writes, natural expiry and cast locals emit nothing |
| `NeigeMobsClearEvent` | One global notification after a committed administrative clear and removal scheduling. Two null selectors mean all. The count includes loaded matches only |
| `NeigeMobsReloadEvent`, `NeigeMobsReloadedEvent` | Cancel a command or `reload()` on the requesting thread for `applied=false`. Successful publication schedules a global revision notification. Startup and offline previews skip these events |

To verify, cancel a spawn and check that the next request can acquire the slot. Cancel the first death and verify that the revived mob retains the slot without producing extra loot. A subsequent kill should yield a single committed operation ID. Clear a different mob and verify that no settlement follows.

## Register a condition and spawn a wolf at a player

The plugin entry point below is `example.GatePlugin`. It registers `ruins:opening` on enable and releases its skill extensions on disable. Call `spawnHere` from your own player command or interaction after checking permissions. Make sure the [sentry](../../../../../server-plugin/src/main/resources/mobs/sentry.yml) and its dependencies have loaded. Registering the condition alone does not spawn anything.

```java
package example;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.script.SkillExtensions;

public final class GatePlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        SkillExtensions.register(this, "condition", "ruins:opening",
                "Caster is in phase one", true, context -> {
                    var input = context.getInput();
                    context.test(input.has("phase") && input.get("phase").getAsInt() == 1);
                });
    }

    public void spawnHere(Player player) {
        player.getScheduler().run(this, task -> {
            var nm = NeigeMobsPlugin.getInstance();
            if (nm == null || !nm.isEnabled() || !player.isOnline()) return;
            var instance = nm.getMobs().spawn("ruins:sentry", player.getLocation());
            if (instance == null) {
                getLogger().warning("Spawn rejected for ruins:sentry");
                return;
            }
            getLogger().info("Spawned " + instance.getSnapshot().getUuid());
        }, null);
    }

    @Override
    public void onDisable() {
        SkillExtensions.release(this);
    }
}
```

The player's scheduler follows the current region. If the player retires before the task runs, this example has no extra state to release. For a fixed location, schedule on the destination with `Bukkit.getRegionScheduler()` and recheck the world, build height and loaded chunk. Keep entity access on the owning thread.

## Verify the integration

Save this single condition node as `plugins/NeigeMobs/drafts/opening.yml`. Run `/neigemobs describe` and find `condition/ruins:opening` under `extensions`. Then run `/neigemobs check condition opening hurt`.

```yaml
# 使用 Java 条件节点。
type: extension
# 对应注册信息。
params:
  # 扩展 ID。
  id: ruins:opening
```

An add-on that depends on NeigeMobs enables after it. Initial definition checks may report `unverified` until the add-on registers its handler. A node without a handler cannot run. Check again after startup. Replace the first `phase` condition in [the counterattack skill](../../../../../server-plugin/src/main/resources/skills/half-health.yml) with the snippet as a list item, keeping `health-crossing` second. Run `/neigemobs check` and `/neigemobs reload`. Use `/neigemobs preview ruins:guardian half-health` to confirm one counterattack on the first crossing and none after healing and crossing again. Restore the original condition and reload before removing the add-on.

The category and namespaced ID form a unique key. Reusing the same pair throws `DUPLICATE_EXTENSION`. Close the `AutoCloseable` returned by `register` to unregister one entry. For bulk removal, pass the original owner object to `SkillExtensions.release`. The example uses the plugin instance. The `true` flag permits preview execution. Enable it only for handlers without external side effects or live world requirements. `context.getInput()` provides a JSON copy of this call's inputs and `getArgument()` exposes the optional `params.argument`. Different regions can call the same handler concurrently. Keep per-call data local.

| Category | Returning a result |
| --- | --- |
| `condition`, `filter` | Use `context.test(boolean)`. In a filter, `target` identifies the current candidate |
| `selector` | Call `select(List<UUID>)` for up to 128 entities from this context, or `position(x, y, z)` for a location |
| `action` | Submit up to 64 supported commands with `submit(name, target, value)`. For example, `context.submit("set-phase", context.getInput().get("caster").getAsString(), 2)`. The value parameter is a `Number`, so it cannot carry a skill name |

## Map arguments

Since 1.5.0, actions, selectors, conditions and filters can use `SkillExtensions.registerMap`. Existing `register` handlers keep receiving text. Both share the category and ID namespace, release handles, preview permissions and reload checks. AI goals keep their own API.

Inspect `extensions[].argument` in `/neigemobs describe`. A `map` handler accepts a YAML mapping and receives an empty map when omitted. A `text` handler accepts nonblank text and receives null when omitted. Wrong types cause `EXTENSION_ARGUMENT`. Unregistered extensions remain `unverified`.

`MapHandler.validate(argument, inputs)` and `MapHandler.run(context, argument)` receive the same read-only tree compiled from the definition. Keys are strings. Values can be strings, decimal integers (Long), finite floating-point numbers (Double), booleans, lists or nested maps. All containers are read-only. Read the current input from `context.getInput()`. In a map callback `context.getArgument()` is null.

Register this condition in `onLoad` and call `SkillExtensions.release(this)` when disabling the add-on. It uses `java.util.Map`, `java.util.Set`, `lombok.NonNull` and `lombok.val`.

```java
SkillExtensions.registerMap(this, "condition", "ruins:minimum", "Minimum roll", true,
        new SkillExtensions.MapHandler() {
            @Override public void validate(@NonNull Map<String, Object> argument, @NonNull Set<String> inputs) {
                if (!(argument.get("minimum") instanceof Number) || !inputs.contains("roll"))
                    throw new IllegalArgumentException("minimum and inputs.roll are required");
            }
            @Override public void run(SkillExtensions.@NonNull Context context, @NonNull Map<String, Object> argument) {
                val inputs = context.getInput().getAsJsonObject("inputs");
                val roll = inputs == null ? null : inputs.get("roll");
                context.test(roll != null && roll.isJsonPrimitive() && roll.getAsJsonPrimitive().isNumber()
                        && roll.getAsDouble() >= ((Number) argument.get("minimum")).doubleValue());
            }
        });
```

```yaml
# 使用 Java 条件扩展。
type: extension
# 每次执行时提供的输入。
inputs:
  # 本次点数。
  roll:
    # 示例使用固定值。
    type: literal
    # 固定值参数。
    params:
      # 测试点数。
      value: 8
# 扩展标识与固定参数。
params:
  # 与注册 ID 一致。
  id: ruins:minimum
  # 附属声明使用映射。
  argument:
    # 达到该点数时条件通过。
    minimum: 5
```

The sample passes with a roll of 8. Raising the minimum to 9 makes it false. Replacing the entire argument with text rejects the reload and keeps the previous definitions active.

## Validate skill extension arguments

In 1.4.0, `SkillExtensions.Handler` adds the default method `default void validate(@Nullable String argument, @NonNull Set<String> inputs) {}`. Its empty implementation keeps existing lambdas working. The signatures of `register` and `run` are unchanged. Validation applies to `extension` nodes in `action`, `selector`, `condition` and `filter`. The AI goal API still handles `goal`.

- `argument` contains the original `params.argument` text or `null` when omitted. `inputs` is a read-only set of input names declared on this node. Check syntax and references only. Validation leaves variables unexpanded and skips `run`. Keep entity access out of the validator. Read actual values from `context.getInput()` at execution time.
- The compiler calls `validate` during the final external reference checks. Asynchronous reloads run this step on the publishing executor. The plugin's `reloadDefinitions()` uses the global region scheduler. `DefinitionCompiler.checkNode` checks synchronously on the calling thread. Validation may precede your add-on's `onEnable`, so avoid state initialized there.
- With `preview=false`, registered handlers still receive validation calls during compilation. Preview execution remains disabled for that handler. An unregistered extension produces `unverified`. Check again after the add-on registers.

Add this method to `GatePlugin` above to register a second condition before the first compilation. It requires the name of a declared input and compares its value with the caster's phase at execution time. The existing `onDisable` releases both conditions.

```java
@Override
public void onLoad() {
    SkillExtensions.register(this, "condition", "ruins:phase-is",
            "Compare the caster phase with a named input", false, new SkillExtensions.Handler() {
        @Override
        public void validate(String argument, java.util.Set<String> inputs) {
            if (argument == null || !inputs.contains(argument))
                throw new IllegalArgumentException("Expected an input name declared on this node");
        }

        @Override
        public void run(SkillExtensions.Context context) {
            var key = context.getArgument();
            var data = context.getInput();
            var fields = data.getAsJsonObject("inputs");
            var expected = key == null || fields == null ? null : fields.get(key);
            context.test(expected != null && expected.isJsonPrimitive()
                    && expected.getAsJsonPrimitive().isNumber()
                    && data.has("phase") && data.get("phase").isJsonPrimitive()
                    && data.get("phase").getAsInt() == expected.getAsDouble());
        }
    });
}
```

Save the following node as `plugins/NeigeMobs/drafts/phase-is.yml`. Restart to load the add-on and run `/neigemobs check condition phase-is hurt`.

```yaml
# 使用附属提供的条件。
type: extension
# 指定扩展和参数。
params:
  # 检查施法者阶段的扩展。
  id: ruins:phase-is
  # 本节点声明的输入名。
  argument: expected
# 条件执行时读取的输入。
inputs:
  # 期望阶段。
  expected:
    # 使用固定数值。
    type: literal
    # 固定值参数。
    params:
      # 阶段编号。
      value: 1
```

Change `argument` to `missing` and check again. The example throws `IllegalArgumentException`, producing `EXTENSION_ARGUMENT` at `params.argument`. Remove the argument and the diagnostic points to `params.id`. Restore `expected` and recheck. Reload skips drafts. The same error in a live definition file causes a reload to return `applied: false` and keep the previous definitions active.

## Work with the current instance

Here `nm` is an enabled `NeigeMobsPlugin.getInstance()`. Operate in the entity's region. Pass UUIDs and immutable data across regions or delays, then resolve the current instance on the entity's scheduler. Discard old references after chunk unload, removal or plugin shutdown.

| Task | Entry point and failure cases |
| --- | --- |
| Look up a mob | `nm.getMobs().find(entity)` can return `null`. Looking up a mob in a foreign region throws `FOREIGN_REGION`. `instance.getMob()` returns the Bukkit `Mob` for any species. `getSnapshot()` gives its UUID, definition ID, phase and level |
| Spawn | `spawn(type, location, level)` accepts `null` for the configured level. Unknown definitions or rejected insertions return `null`. Invalid levels, wrong regions or unloaded locations throw exceptions |
| Control behavior | `instance.setPhase(2)` saves the new phase and updates viewers. `instance.signal("rally", senderUuid)` reports whether the signal was queued. `getParentId()`, `getOwnerId()` and `getChildren()` distinguish the direct parent, owner and children |
| Request a spawn | Call `nm.getMobs().getSpawners().request("ruins:post")` in the point's region. Check `reason()` and the nullable `entity()`. Enable the point first as described in [spawning](spawning.md) |
| Variables | Use `instance.getVariables()` for a mob. For a player, check `nm.getVariables().playerState(player)` for `VariableSet.State.READY` before calling `nm.getVariables().player(player)`. Handle exceptions if the state changes in between. Get a new handle on reconnect. See [variables](state-and-variables.md) |
| Check and reload | `nm.getDefinitions().check("condition", "hurt", yaml)` validates one node. `nm.reloadDefinitions()` returns a `CompletableFuture<JsonObject>`. Inspect `status`, `applied` and `active-revision` on completion. Another pending reload yields `BUSY`. Keep the region thread free while waiting |
| Check client support | `nm.hasClient(player)` checks the current handshake and `nm.getLinks().isViewReady(player)` checks view synchronization. [NeigeEngine](client-effects.md) handles models and animations separately |

## Remove mobs

Check caller permissions in the add-on. Each independent call returns a `CompletableFuture<Integer>` and can be made across regions without keeping a Bukkit entity reference.

| Target | Call |
| --- | --- |
| One UUID | `nm.getMobs().kill(uuid)` |
| One NM definition ID | `nm.getMobs().killType("ruins:sentry")` |
| All NM mobs on this backend | `nm.getMobs().killAll()` |

Success means the ledger transaction has committed and loaded targets have been submitted to their entity schedulers. The result counts newly marked loaded targets. Actual removal runs in batches. Storage or scheduling failures complete the future exceptionally. A malformed type throws `IllegalArgumentException` immediately. No chunk loads are required. Never block a region thread waiting for the future.

To keep a new wave, schedule its `spawn` calls on the destination region from a successful completion callback. See the [commands](getting-started.md) for scope and spawner behavior. Back up and restore worlds together with `deaths.sqlite`.

### Timing in 1.2.1

An ordinary unload before vanilla death starts cancels that claim. Wait for registration checks on re-entry even if the server reuses the same Java object. A stale callback cannot release a newer claim. Check `lives` and `life-limit` in `ledgerStatus()`. At capacity, `spawn` returns `null` while existing mobs can still recover and settle.

`MobService.isLedgerReady()` reports availability. Use `ledgerStarted()` to arrange work after startup. Callbacks have no region guarantee. Never wait on futures on a tick thread.

`spawn` still returns an inserted instance synchronously. A spawner `request` returns its UUID. The mob is protected until registration commits. On the entity scheduler, check validity and `MobInstance.isReady()` before dealing damage. If the ledger is unavailable, spawning may return `null` and pending mobs pause. Death claims and cancellation can span ticks. Returning from `damage()` alone tells you nothing about rewards or released capacity.

Removal waits for earlier claims and blocks later ones on its targets. The removal future completes after commit and scheduling. New mobs spawned after a type clear receive the new generation.

## Extend AI, navigation and attributes

Access these registries through `nm.getMobs()`. Register with an enabled plugin instance. Keep each returned `AutoCloseable`, close it when no longer needed and handle any close failure. NeigeMobs also releases the plugin's registrations on its disable event. Register again on enable.

- `getGoals().register(plugin, id, description, handler)` corresponds to `type: extension` under `ai.goals`. The callback receives a `MobInstance` through `context.getMob()` and an optional argument through `getArgument()`. See [AI goals](ai-goals.md) for scheduling.
- `getNavigation().register(plugin, id, navigator)` adds a navigator. `move(mob, destination, speed)` reports whether it took over movement. `stop(mob)` releases control. `instance.navigate` rejects an unloaded destination or one in another world or region.
- `getAttributes().register(plugin, type, name, calculator)` reserves a mob definition ID and attribute name pair. The calculator receives the instance, name, base value and a `DoubleSupplier` for the vanilla result. Call `instance.invalidateAttribute(name)` when an external value used in the calculation changes. See [attributes and levels](attributes-and-levels.md).
