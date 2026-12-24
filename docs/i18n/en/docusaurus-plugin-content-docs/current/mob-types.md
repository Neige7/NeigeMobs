# Choosing a mob type

Start with `skeleton` for an archer or `spider` for a climber. The `type` determines the vanilla appearance, hitbox, movement and default behavior. The top-level ID identifies your configuration. Several IDs can share the same species.

## Place a gate guard

Save this definition in `plugins/NeigeMobs/mobs/gate.yml`. The guard keeps its vanilla AI and glows so you can spot it at a distance. Choose an open space under a roof. Skeletons still burn in sunlight.

```yaml
guide:gate: # Unique ID for the gate guard.
  type: skeleton # Keep the vanilla skeleton's abilities.
  params: # Spawn settings.
    max-health: 40 # Start with 40 health points.
    options: # Entity options.
      glowing: true # Show a glowing outline.
```

1. Run `/neigemobs check`. If the check passes, run `/neigemobs reload` and wait for `applied=true`.
2. Run `/neigemobs spawn guide:gate` in game. A glowing skeleton should appear at your feet. Ordinary skeletons that spawn naturally are unaffected.
3. To adjust follow range, speed or health, run `/neigemobs describe mob skeleton` to see the fields supported on your server. See [Attributes and levels](attributes-and-levels.md) for values and [AI goals](ai-goals.md) for targeting, pursuit and patrols.

## Supported species

Paper and Folia 26.3 and Paper 1.20.1 share these **79** values for `type`. Use lowercase names with hyphens, such as `iron-golem`. Vanilla clients see the corresponding Minecraft mob. Configure [custom models and effects](client-effects.md) separately.

```text
allay axolotl bat bee blaze camel cat cave-spider chicken cod cow creeper
dolphin donkey drowned elder-guardian ender-dragon enderman endermite evoker
fox frog ghast giant glow-squid goat guardian hoglin horse husk illusioner
iron-golem llama magma-cube mooshroom mule ocelot panda parrot phantom pig
piglin piglin-brute pillager polar-bear pufferfish rabbit ravager salmon sheep
shulker silverfish skeleton skeleton-horse slime sniffer snow-golem spider
squid stray strider tadpole trader-llama tropical-fish turtle vex villager
vindicator wandering-trader warden witch wither wither-skeleton wolf zoglin
zombie zombie-horse zombie-villager zombified-piglin
```

Another **11** species are available on 26.3, bringing the total to 90. When deploying the same pack on [1.20.1](compatibility-1201.md), remove these definitions and references to them. The full configuration check validates even mobs you never spawn.

```text
armadillo bogged breeze camel-husk copper-golem creaking happy-ghast nautilus
parched sulfur-cube zombie-nautilus
```

The base class must be a vanilla `Mob`. Players, armor stands, vehicles, projectiles, display entities and individual dragon parts do not qualify. The source lists are available for [26.3](https://github.com/Neige7/NeigeMobs/blob/main/server-plugin/src/modern/mob-types.txt) and [1.20.1](https://github.com/Neige7/NeigeMobs/blob/main/server-1201/src/main/mob-types.txt).

## Handling existing mobs

- Keep the ID and species paired once a mob has been saved. To replace your guard with a spider, create `guide:wall-guard`, update the [spawner](spawning.md) to use the new ID, then retire the old guards.
- If you see `BASE_MISMATCH` during restoration, the original entity stays in place. Restore the original `type` under the old ID, check and reload the definitions, then let the affected chunk load again.
- Choose a species suited to its environment. Aquatic mobs need a suitable body of water and flying requires a compatible navigator. NeigeMobs protects `zombie` from sunlight. Other species follow their own sunlight rules.
