# NeigeMobs 1.5.0

[简体中文](README.md) · **English**

**NeigeMobs is a free, open source Minecraft mob plugin for 26.3 and 1.20.1.** Configure mobs, AI, skills, spawns and drops with YAML and JavaScript. The server resolves combat. The client mod is optional.

[Online manual](https://neige7.github.io/NeigeMobs/en/) · [English manual](docs/README.en.md) · [Codex skill](.agents/skills/neige-mobs/SKILL.md#english) · [Sponsors](#sponsors) · [GPLv3](LICENSE)

| Section | Guides |
| --- | --- |
| Getting started | [Installation](docs/i18n/en/docusaurus-plugin-content-docs/current/getting-started.md) · [Compatibility](docs/i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md) · [Your first mob](docs/i18n/en/docusaurus-plugin-content-docs/current/first-mob.md) · [Recipes](docs/i18n/en/docusaurus-plugin-content-docs/current/recipes.md) |
| Mobs and spawning | [Types](docs/i18n/en/docusaurus-plugin-content-docs/current/mob-types.md) · [Stats and levels](docs/i18n/en/docusaurus-plugin-content-docs/current/attributes-and-levels.md) · [AI goals](docs/i18n/en/docusaurus-plugin-content-docs/current/ai-goals.md) · [Bosses and minions](docs/i18n/en/docusaurus-plugin-content-docs/current/bosses.md) · [Spawners](docs/i18n/en/docusaurus-plugin-content-docs/current/spawning.md) · [Equipment and loot](docs/i18n/en/docusaurus-plugin-content-docs/current/loot.md) |
| Skills and combat | [Skills](docs/i18n/en/docusaurus-plugin-content-docs/current/skill-system.md) · [Combat events](docs/i18n/en/docusaurus-plugin-content-docs/current/combat-events.md) · [Conditions and targets](docs/i18n/en/docusaurus-plugin-content-docs/current/conditions-and-targets.md) · [State and variables](docs/i18n/en/docusaurus-plugin-content-docs/current/state-and-variables.md) · [JavaScript](docs/i18n/en/docusaurus-plugin-content-docs/current/javascript.md) · [Client effects](docs/i18n/en/docusaurus-plugin-content-docs/current/client-effects.md) |
| Development | [Server API](docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md) · [Upgrades](docs/i18n/en/docusaurus-plugin-content-docs/current/upgrading.md) · [Troubleshooting](docs/i18n/en/docusaurus-plugin-content-docs/current/troubleshooting.md) · [Source and builds](docs/i18n/en/docusaurus-plugin-content-docs/current/source-guide.md) |

In 1.5.0, add-ons can use [map arguments](docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md#map-arguments) through `SkillExtensions.registerMap`. Inspect each extension's argument type with `/neigemobs describe` and run `/neigemobs check` before reloading. Existing text handlers [require no manual migration](docs/i18n/en/migrations/1.5.0.md).

In 1.3.1, builds, tests and offline tools use Nashorn 15.11.10, matching NeigeItems 1.22.3. The full NeigeItems plugin supplies the engine on the server. [No manual migration is required](docs/i18n/en/migrations/1.3.1.md).

1.3.0 adds a [Java API and Bukkit events](docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md). Use `getApi()` for lookups, spawning and owner-thread tasks. Add-ons can intercept combat and skills and track committed deaths by operation UUID. Existing service access remains available. [No manual migration is required](docs/i18n/en/migrations/1.3.0.md).

## Installation

Download the `ServerPlugin` for your Minecraft version from [GitHub Releases](https://github.com/Neige7/NeigeMobs/releases). Add the optional `ClientMod` and the shared `Velocity-ProxyPlugin` from the same release as needed. Before upgrading, [back up configurations and saved data](docs/i18n/en/docusaurus-plugin-content-docs/current/upgrading.md) and move older JARs out of the loading directories.

| Minecraft | Backend | Optional client | Java for game and backend |
| --- | --- | --- | --- |
| 26.3 | Paper or Folia | NeoForge 26.3.0.117 | 25 |
| 1.20.1 | Paper build 117 | Forge 47.3.0, 47.4.1 | 17 |

In 1.2.2, backends report basic statistics through [bStats](docs/i18n/en/docusaurus-plugin-content-docs/current/getting-started.md#bstats) in NeigeItems under project ID `36294`. [No manual migration is required](docs/i18n/en/migrations/1.2.2.md). To opt out, set `enabled: false` in the backend's `plugins/bStats/config.yml` and restart. Other plugins share this setting.

NeigeMobs supports [removal by UUID, definition or backend](docs/i18n/en/docusaurus-plugin-content-docs/current/getting-started.md#remove-mobs) and a [registration limit and offline audit](docs/i18n/en/docusaurus-plugin-content-docs/current/upgrading.md). Back up worlds and plugin data together. Death events can span ticks. After a crash, unresolved claims close without rewards.

If Forge 47.3.0 fails to start with a `ResourceLocation.parse` error, update the client mod to 1.0.1 or later.

Install NeigeMobs, the separately downloaded [full NeigeItems plugin](https://github.com/Neige7/NeigeItems-Kotlin/releases) and `MySQLSaferModified-1.2.7.jar` in each backend’s `plugins/` directory. The latter is available under **Assets** on the same release and in [this repository](libs/MySQLSaferModified-1.2.7.jar). Install each dependency once. Configure the database in MySQLSaferModified. NeigeMobs requires both dependencies to be ready before it can start.

When using Velocity, install the proxy plugin in the proxy’s `plugins/` directory and run Velocity on Java 25. For mob types, phases and warnings, put the matching client mod in the game instance’s `mods/` directory. Custom models and animations use the optional [NeigeEngine](https://github.com/Neige7/NeigeEngine/releases). See [Version compatibility](docs/i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md) and [Client effects](docs/i18n/en/docusaurus-plugin-content-docs/current/client-effects.md).

## Ask your own agent

**Neige (QQ 2468629609) developed this project entirely with AI.** Join QQ group **1136761585** for community discussion. Ask your own agent about usage and configuration. The author does not provide private support for these questions.

Open the complete repository in Codex or another agent that supports skills and load [`$neige-mobs`](.agents/skills/neige-mobs/SKILL.md#english). Describe your game version, use case and expected behavior. Ask the agent to check its configuration and verification steps against the current source and manual.

The author recommends frontier models from OpenAI, Anthropic or Google for reading source and editing configuration, and advises against using DeepSeek (DS), Doubao or GLM for this project.

If the existing features cannot support your use case, [open an issue](https://github.com/Neige7/NeigeMobs/issues) with the scenario, expected behavior and what you tried. For bugs, include versions, minimal reproduction steps and redacted errors. See [Troubleshooting](docs/i18n/en/docusaurus-plugin-content-docs/current/troubleshooting.md) for common problems.

## Sponsors

Thank you to our sponsors! Each donation helps us develop and maintain NeigeEngine, NeigeMobs, NeigeDungeon and [NeigeAttribute](https://github.com/Neige7/NeigeAttribute).

| Sponsor | Contribution |
| --- | ---: |
| ki | CNY 2200 |
| 11 | CNY 500 |
| fake | CNY 426 |
| 今夕 | CNY 100 |
| 扎啤奶蛙 | CNY 100 |
| 云 | CNY 100 |
| 午夜 | CNY 100 |
| 枕头 | CNY 100 |
| 绝世嘉豪 | CNY 100 |

Thanks also to everyone who shares feedback, reproduction steps and configuration examples. If you find NeigeEngine, NeigeMobs, NeigeDungeon or NeigeAttribute useful, you can [support Neige on Afdian](https://ifdian.net/a/Neige).

## Development

- Follow the [source guide](docs/i18n/en/docusaurus-plugin-content-docs/current/source-guide.md) to prepare the game libraries and install the Nashorn 15.11.10 fork with its POM in local Maven. Use JDK 25 to run `bash gradlew buildBoth` or `gradlew.bat buildBoth` on Windows. Each module writes JARs to its own `build/libs/` directory.
- Gradle resolves the NeigeItems API from Maven. The [preparation script](.github/scripts/prepare-platforms.py) fetches both NeigeEngine builds. The repository provides MySQLSaferModified in `libs/`. Only compilation, tests and offline tools use the Nashorn JAR that Shadow relocates during the build. The five packages and release attachments exclude it. At runtime, NeigeMobs uses the engine bundled with NeigeItems. For add-ons, see the [server API](docs/i18n/en/docusaurus-plugin-content-docs/current/server-api.md).
- In `docs/`, run `npm ci`. Preview English with `npm start -- --locale en` or Chinese with `npm start`. Run `npm run build` for both languages.

## GitHub Actions

When a push to `main` only changes the root `README.md`, `README.en.md` or files under `docs/` or `.agents/skills/`, Pages still updates the documentation and Actions skips the plugin build and release.

If the push changes any other file, the [release workflow](.github/workflows/release.yml) prepares the game libraries and runs `buildBoth` with the Wrapper. After checks pass, the release includes both server plugins, both client mods, the shared Velocity plugin and a separate MySQLSaferModified JAR. See the [package table](docs/i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md).

Update `version` in `gradle.properties` before a release. The first release for a version uses the version number as its tag, for example `1.0.0`. Later commits for that version get prerelease tags like `1.0.0-build.<commit>`, preserving the stable release. Rerunning an already published commit skips publication.

The [documentation workflow](.github/workflows/pages.yml) updates `gh-pages` separately. For initial setup, select the root of that branch in [Pages settings](docs/README.en.md#github-pages). Both workflows also support manual runs on `main` from Actions.

## License

NeigeMobs uses the [GNU General Public License version 3](LICENSE) (`GPL-3.0-only`). Third-party components retain their respective licenses and copyright notices.
