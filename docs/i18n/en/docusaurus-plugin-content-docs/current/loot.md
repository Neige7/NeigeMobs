# Equipment and loot tables

NeigeItems defines item materials, names and enchantments. NeigeMobs equips mobs by item ID and decides what to roll and who can pick it up after a confirmed death. The same settings work on both server versions without a client mod.

## Equip a guard and give it a chance to drop gems

Create a sword called `GuardBlade` and a gem called `RuinsGem` in NeigeItems, or replace both IDs below with existing items on your server. Save the guard in `plugins/NeigeMobs/mobs/keeper.yml`.

```yaml
guide:keeper: # Guard ID.
  type: zombie # Zombies can hold weapons.
  params: # Gear and rewards.
    equipment: # Gear on spawn.
      main-hand: GuardBlade # Replace with your sword ID.
    drops: # Evaluate rewards independently.
      - type: experience # Add public experience orbs.
        params: # Experience settings.
          amount: 7 # Seven experience points.
      - type: table # Roll a shared table.
        params: # Table reference.
          table: guide:cache # Use the definition below.
```

Save the shared rewards in `plugins/NeigeMobs/drop-tables/cache.yml`. Other mobs can reference `guide:cache` too. Each entry has a `weight` alongside its `type`. The gem entry has a `3 / (3 + 1)` chance of being selected, followed by its own 0.8 chance. Each kill therefore has a **60%** chance to award two gems. Both outcomes add 7 public experience points.

```yaml
guide:cache: # Supply table ID.
  type: weighted # Choose one entry by weight.
  params: # Roll settings.
    drops: # Each candidate carries its weight.
      - type: item # Create a NeigeItems item.
        weight: 3 # Three shares for gems.
        params: # Item settings.
          item: RuinsGem # Replace with your gem ID.
          amount: 2 # Two gems per reward.
          chance: 0.8 # Apply an 80% chance after selection.
          recipient: highest-contributor # Reserve for the top contributor.
      - type: nothing # Award no item.
        weight: 1 # One share for an empty roll.
```

Run `/neigemobs check` to verify the item and table references, then `/neigemobs reload`. Spawn the guard with `/neigemobs spawn guide:keeper` and check its main hand. To verify ownership, temporarily set the empty entry's `weight` to 0 and the item's `chance` to 1. Have two players attack so the top contributor and final attacker differ. Check that the former gets the gems. Restore the original settings and reload afterwards.

## Scale rewards by mob level

Set the gem entry's `weight` to `"<level>"`. A level 1 mob selects gems half the time and a level 3 mob selects them three quarters of the time. With `chance: 0.8` the final chances are 40% and 60%. To enable gems from phase two onward, use `weight: "js: global.phase >= 2 ? 3 : 0"`.

`weight`, `params.chance` and `params.amount` accept [NeigeItems Evaluators](state-and-variables.md#evaluator). Death rewards expose `<level>`, `<phase>`, `<mobId>`, `<caster>` and `<event>`. The event is `death`. When there is a player killer, `<trigger>` holds the UUID. Only a killer owned by the current region is bound to `player`. Contributors share a single roll.

## Equipment and drop rates

- `params.equipment` supports `main-hand`, `off-hand`, `head`, `chest`, `legs` and `feet`. The older `params.item` also sets the main hand. Use only one setting for that slot. Only specified slots are populated at spawn, with their vanilla drop chance set to 0. Restored mobs keep their saved gear.
- The `equip` action replaces equipment using `slot` and `item`. Its `drop-chance` ranges from 0 to 1, defaults to 0 and follows vanilla drop rules. `copy-equipment` copies to the caster from the first valid source other than a player or the caster. By default it checks all six slots, skips empty source slots and sets copied slots' drop chances to zero.
- The `wearing` [condition or filter](conditions-and-targets.md) requires `slot` and exactly one of `material` or `item`. Use `material: iron-helmet` to match a material or `item` for an exact NeigeItems ID. `enchantment-level` takes a name such as `minecraft:unbreaking`. Omitting the slot or using `all` adds up direct enchantment levels across the six slots.

## Roll order and ownership

The mob's `params.drops` and `type: all` tables process entries independently in order and reject `weight`. A `weighted` table evaluates each weight once per roll. Omitted weights default to 1. Zero disables an entry and all zeros award nothing. The legacy `params.weights` array still accepts one positive number per candidate. Use only one format per table.

Only a selected `item`, `experience` or `table` checks `chance`, which ranges from 0 to 1 and defaults to 1. A table reference's chance controls entry into the entire nested table. Selecting `nothing` or failing a chance check ends that roll without a retry. Item counts range from 1 to 64 and experience from 1 to 32767 points, both integers. An invalid weight skips that roll. An invalid chance or amount skips the affected entry. The server logs the field location. Experience orbs are public and leave existing experience and other vanilla drops intact.

| `item.params.recipient` | Eligible players |
| --- | --- |
| `ground` | Public pickup, the default |
| `killer` | The player credited with the kill by Minecraft |
| `highest-contributor` | The top contributor in the current world, with ties going to the first recorded player |
| `contributors` | One copy for each contributor still listed in the current world, all sharing one roll |

Personal rewards use vanilla ownership on dropped items. If nobody qualifies, the personal entry is skipped. Threat changes leave contributions intact, as explained in [Bosses and guards](bosses.md).

Vanilla death processing starts after a durable claim. Cancelled deaths and administrative removal grant no rewards. A confirmed death rolls once. Extra rewards are scheduled in the death region only after the life, slot, cooldown and encounter transaction commits. A crash, chunk unload or item creation failure can prevent delivery. Nothing is replayed. Vanilla loot, third-party scripts and inventories lie outside this transaction. Rolling them back separately can affect item counts.

## If validation fails

Run `/neigemobs describe drop` and `/neigemobs describe drop-table` for parameters. A mob accepts up to 32 drops and a table accepts 1–32 entries. Tables may nest without cycles. The expansion limit is 64 nodes, including the references themselves. Add independent entries and take the largest branch for a single draw. Entries with `chance: 0` still count during validation. Check any references marked `unverified` on the live server if the offline tool lacked a NeigeItems catalog.
