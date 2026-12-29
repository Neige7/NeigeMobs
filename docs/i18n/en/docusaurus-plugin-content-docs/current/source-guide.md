# Source code, builds and Codex

Start with a checkout of [NeigeMobs](https://github.com/Neige7/NeigeMobs). For prebuilt packages see [getting started](getting-started.md). For add-on development start with the [server API](server-api.md).

## Find the implementation

Read each module, class and member reference relative to `pers.neige.mobs`. For example, `server-plugin:entity.MobService#spawn` points to `spawn` in `server-plugin/src/main/java/pers/neige/mobs/entity/MobService.java`. This map includes package-private and private methods for tracing behavior.

| Area | Start with | Follow up |
| --- | --- | --- |
| Load and publish definitions | `server-plugin:definition.DefinitionStore#reloadAsync` | `server-plugin:definition.DefinitionCompiler#rule`, `server-plugin:definition.NodeCatalog#describe` |
| Spawn, persistence and attributes | `server-plugin:entity.MobService#spawn` | `server-plugin:entity.MobInstance#configure`, `common:common.MobSnapshot#decode` |
| AI and skills | `server-plugin:entity.MobAi#install` | `server-plugin:combat.HurtSkills#dispatch`, `server-plugin:script.ScriptProgram#execute` |
| Damage and drops | `server-plugin:entity.MobService#damage` | `server-plugin:entity.MobService#onDeath`, `server-plugin:entity.MobItems#drop` |
| Spawners and variables | `server-plugin:entity.SpawnService#request` | `server-plugin:entity.SpawnLedger#reserve`, `server-plugin:variable.VariableService#spawner` |
| Connections and models | `server-plugin:network.ClientLinks#onPluginMessageReceived` | `common:common.network.ClientViews#receive`, `server-plugin:network.EngineViews#update` |

- `common` contains data models and the protocol. Its classes ship in each installable JAR.
- Both backends use the code and resources in `server-plugin/src/main`. Game internals for 26.3 live in `server-plugin/src/modern` and those for 1.20.1 in `server-1201/src/main`. `gradle/mob-types.gradle` generates classes from each platform's `mob-types.txt`, `attributes.txt` and `mob.java.template`. Edit those inputs and rebuild. Files under `build/generated/` will be regenerated.
- `client-mod` targets NeoForge, `client-1201` targets Forge and `proxy-plugin` is the shared Velocity bridge. Check protocol changes with both mod loaders and players without the mod. See [compatibility](compatibility-1201.md).

## Build both versions

Install JDK 25, JDK 17 and Python 3.10 or newer. Set `JAVA_HOME` to JDK 25 and `JAVA_HOME_17_X64` to JDK 17. The project Wrapper uses JDK 25. The `common` and two `-1201` modules target Java 17. During dependency preparation, the script runs the Forge MDK's own Wrapper with JDK 17.

Before the first build, use JDK 21, Git, Ant and Maven to run these commands from the repository root. Use the same [Nashorn fork](https://github.com/Neige7/nashorn/tree/f6ab51eee21cd3ebee41027669feb932d2749e3a) as NeigeItems 1.22.3. Install the POM with the JAR to resolve ASM 9.11.1. Skip this step if the same version is already installed.

```bash
git clone https://github.com/Neige7/nashorn.git build/nashorn-source
(
  cd build/nashorn-source
  git checkout --detach f6ab51eee21cd3ebee41027669feb932d2749e3a
  ant -f make/nashorn/build.xml artifacts
  artifact=build/nashorn/artifacts/nashorn-core-15.11.10
  mvn -B install:install-file -Dfile="$artifact.jar" -DpomFile="$artifact.pom"
)
```

Switch back to JDK 25 for Gradle. The root `relocateNashorn` task uses Shadow to relocate Nashorn and ASM to the NeigeItems packages for compilation, unit tests and `mobTool` on both platforms.

Run from the repository root. On Windows the project build command can be `.\gradlew.bat --no-daemon --max-workers=2 buildBoth`. Use `python` if that is how your Python installation is named.

```bash
python3 .github/scripts/prepare-platforms.py
bash gradlew --no-daemon --max-workers=2 buildBoth
```

Preparation downloads build dependencies, puts tools under `build/ci/` and writes to `platforms/` in the checkout. Use a dedicated build directory to keep running installations separate. If you have an equivalent tree, skip preparation and pass `-Pplatform_root=absolute-path` to Gradle. This setting affects only where Gradle reads inputs. The main files are arranged as follows.

```text
platforms/
  26.3/
    paper-resource-server/
      versions/26.3/paper-26.3.jar
      libraries/
      plugins/NeigeEngine.jar
    client/.minecraft/libraries/
    velocity-proxy/velocity.jar
  1.20.1/
    paper/
      versions/1.20.1/paper-1.20.1.jar
      libraries/
      plugins/NeigeEngine.jar
    client/libraries/
    compile/forge-mapped.jar
    compile/srg_to_official.tsrg
    compile/renamer.jar
```

Gradle resolves the NeigeItems API from Maven and reads MySQLSaferModified from the repository's `libs/` directory. The five NeigeMobs packages and release attachments exclude Nashorn and ASM. NeigeEngine is required for compilation and optional at runtime.

Install the full NeigeItems plugin and MySQLSaferModified in the backend's `plugins/` directory. The server uses the Nashorn engine bundled with NeigeItems. No separate script engine installation is needed. See `gradle/server-dependencies.gradle` for the dependency declarations.

`buildAll` targets 26.3 and `build1201` targets 1.20.1. Both include the proxy module. `buildBoth` runs both builds and their unit tests. Look for the artifacts in each module's `build/libs/` directory. For Forge use the output of `reobfJar`. The JAR under `build/dev/` is for development only. The release workflow copies platform JARs into `build/release/` with version and platform labels.

## Validate definitions with mobTool

`mobTool` runs offline on the module's compile classpath. Paths in the arguments are relative to the repository root. Inspect the action, check the [damage fragment](../../../../../server-plugin/src/main/resources/drafts/damage.yml), then check and preview a complete standalone example.

```bash
bash gradlew -q :server-plugin:mobTool --args="describe action damage"
bash gradlew -q :server-plugin:mobTool --args="fragment action server-plugin/src/main/resources/drafts/damage.yml hurt"
bash gradlew -q :server-plugin:mobTool --args="check examples/script-cast"
bash gradlew -q :server-plugin:mobTool --args="preview examples/script-cast ruins:guardian half-health"
```

Use `:server-1201:mobTool` as the task name for the other version. Pass `check` the directory containing folders such as `mobs/` and `skills/`. Each folder under `examples/` is independent. Check for duplicate IDs before merging examples. To read a fragment from standard input, use `-` in place of the filename.

The tool emits a single JSON line. A `failed` result fails the task. An `unverified` result needs another check in an environment that provides the missing dependencies. The `half-health` preview expects a guardian with 100 health. It checks that the first crossing changes phase and deals 8 points to the target, then that healing and crossing again do not trigger a second hit. Check other game behavior on the target backend. See [troubleshooting](troubleshooting.md) to distinguish compilation, publication and runtime behavior.

## Maintain the bilingual site and project skill

Invoke `$neige-mobs` in Codex. For example, ask it to locate the guardian's first half-health counterattack, show where to edit its condition and check the preview on both versions. `.agents/skills/neige-mobs/SKILL.md` links to code, examples and manuals by task.

Keep the same document ID in `docs/` for Chinese and `docs/i18n/en/docusaurus-plugin-content-docs/current/` for English. When adding a page, update `docs/sidebars.js` and the corresponding skill links for both languages. `docs/scripts/catalog.js` groups bundled examples. Edit the original YAML under `server-plugin/src/main/resources/` and rebuild the site. Use Node.js 22 or newer and run from the repository root.

```bash
python3 -B .agents/skills/neige-mobs/scripts/check_sources.py
cd docs
npm ci
npm run build
```

`gradle.properties` supplies the version. For a release, check the repository overview, both manual locales, the bundled `migrations/index.yml` and the migration notes for that version. Follow the [upgrade procedure](upgrading.md) to document affected settings, verification and rollback. Website-only edits do not require new game packages.
