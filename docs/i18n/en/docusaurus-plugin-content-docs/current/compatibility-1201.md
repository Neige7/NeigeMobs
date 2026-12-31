# Installation and compatibility across versions

The table shows the [GitHub Release](https://github.com/Neige7/NeigeMobs/releases) filenames for 1.4.0. For a different release, match the Minecraft version and component names, keeping all NeigeMobs components on that release. Install a compatible full copy of NeigeItems on every backend. See [Getting started](getting-started.md) for database setup.

| Environment | Release asset | Destination |
| --- | --- | --- |
| 26.3 · Paper / Folia | `NeigeMobs-MC26.3-ServerPlugin-Paper-Folia-v1.4.0.jar` | Backend `plugins/` |
| 26.3 · NeoForge 26.3.0.117 | `NeigeMobs-MC26.3-ClientMod-NeoForge-v1.4.0.jar` | Optional client `mods/` |
| 1.20.1 · Paper build 117 | `NeigeMobs-MC1.20.1-ServerPlugin-Paper-v1.4.0.jar` | Backend `plugins/` |
| 1.20.1 · Forge 47.3.0, 47.4.1 | `NeigeMobs-MC1.20.1-ClientMod-Forge-v1.4.0.jar` | Optional client `mods/` |
| Velocity | `NeigeMobs-Velocity-ProxyPlugin-v1.4.0.jar` | Proxy `plugins/` |
| MySQLSaferModified | `MySQLSaferModified-1.2.7.jar` | Each backend `plugins/` |

Use Java 25 for the 26.3 backend and client, Java 17 for 1.20.1, and Java 25 for Velocity in either setup. Install the proxy plugin only on Velocity. Use separate worlds and databases for the two Minecraft versions. NeigeMobs does not convert game protocols or world data.

Both game versions support [skill extension validation](server-api.md#validate-skill-extension-arguments). Release 1.4.0 retains the existing add-on registration and execution interfaces. The client and proxy protocols are unchanged. Run `/neigemobs check` on the destination backend after loading the add-ons that provide the extensions.

## Porting definitions from 26.3 to 1.20.1

1. Copy definitions into the destination backend’s own configuration directory, preserving subdirectories. Both versions share the YAML format, default JS, variable scopes and skill invocation rules.
2. Run `/neigemobs describe mob wolf` to inspect fields on this platform. The versions share 79 [base species](mob-types.md). The 11 additional species in 26.3 include `breeze` and `copper-golem`. These names fail validation on 1.20.1. Give a replacement species a new ID to avoid a conflict with saved entities.
3. Check [attributes](attributes-and-levels.md), items, enchantments, potions, particles and sounds on the destination. There are 40 attribute keys on 26.3 and 13 on 1.20.1. Giving a cow attack damage does not add a melee goal. Item IDs must exist in NeigeItems on the destination backend.
4. Run `/neigemobs check` and resolve failures before `/neigemobs reload`. Spawn a mob on the destination and check targeting, hits and drops. Folia may exclude candidates outside the current region. Begin with the caster, target and spawner in the same loaded region.

## What players need

| Player setup | Capabilities and checks |
| --- | --- |
| Vanilla game | Players can participate in combat and see vanilla entities and supported warnings. A player running `/neigemobs status` should expect `client-ready: false`. |
| NeigeMobs Mod only | After the handshake, `client-ready` and `views-ready` should both be `true`. The client receives logical types, phases and warnings. |
| NeigeEngine only | The engine negotiates independently. With both engine components and resources available, players can use engine models. This does not raise the NeigeMobs client count. |
| Both mods | Check both connections and resources separately. Receiving phase updates still requires a matching model preset for an appearance change. |

Run `/neigemobs status` again after changing backends. The `clients` field counts completed NeigeMobs handshakes on the current backend. The `neige-engine` field only reports whether the backend engine is enabled. See [Client effects](client-effects.md) and [Troubleshooting](troubleshooting.md).
