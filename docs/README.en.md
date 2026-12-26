# NeigeMobs English manual

[简体中文](README.md) · **English** · [Read online](https://neige7.github.io/NeigeMobs/en/) · [Sponsors](../README.en.md#sponsors) · [GitHub](https://github.com/Neige7/NeigeMobs)

NeigeMobs is a free, open source Minecraft mob plugin by Neige. [Choose a server version](i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md), then [build your first mob](i18n/en/docusaurus-plugin-content-docs/current/first-mob.md) and verify its spawn, damage and skills. The client mod is optional.

Join QQ group **1136761585**. For usage questions, ask your agent to load the [project skill](../.agents/skills/neige-mobs/SKILL.md) and check the source. Describe missing features and your use case in [Issues](https://github.com/Neige7/NeigeMobs/issues). You can also [support Neige on Afdian](https://ifdian.net/a/Neige).

## Browse by topic

- **Getting started**　[Install NeigeMobs](i18n/en/docusaurus-plugin-content-docs/current/getting-started.md) · [Versions and dependencies](i18n/en/docusaurus-plugin-content-docs/current/compatibility-1201.md) · [Build your first mob](i18n/en/docusaurus-plugin-content-docs/current/first-mob.md) · [Recipes](i18n/en/docusaurus-plugin-content-docs/current/recipes.md)
- **Mobs and spawning**　[Mob types](i18n/en/docusaurus-plugin-content-docs/current/mob-types.md) · [Attributes and levels](i18n/en/docusaurus-plugin-content-docs/current/attributes-and-levels.md) · [AI goals](i18n/en/docusaurus-plugin-content-docs/current/ai-goals.md) · [Bosses and minions](i18n/en/docusaurus-plugin-content-docs/current/bosses.md) · [Spawners](i18n/en/docusaurus-plugin-content-docs/current/spawning.md) · [Equipment and loot](i18n/en/docusaurus-plugin-content-docs/current/loot.md)
- **Skills and combat**　[Skill system](i18n/en/docusaurus-plugin-content-docs/current/skill-system.md) · [Combat events](i18n/en/docusaurus-plugin-content-docs/current/combat-events.md) · [Conditions and targeting](i18n/en/docusaurus-plugin-content-docs/current/conditions-and-targets.md) · [State and variables](i18n/en/docusaurus-plugin-content-docs/current/state-and-variables.md) · [JavaScript](i18n/en/docusaurus-plugin-content-docs/current/javascript.md) · [Client effects](i18n/en/docusaurus-plugin-content-docs/current/client-effects.md)
- **Development and maintenance**　[Server API](i18n/en/docusaurus-plugin-content-docs/current/server-api.md) · [Upgrading](i18n/en/docusaurus-plugin-content-docs/current/upgrading.md) · [Troubleshooting](i18n/en/docusaurus-plugin-content-docs/current/troubleshooting.md) · [Source guide](i18n/en/docusaurus-plugin-content-docs/current/source-guide.md)

## Preview locally

Run the following commands in `docs/` in a full checkout. Docusaurus reads the plugin version from `gradle.properties` at the repository root and builds examples from the server resources. No game or database is required. Use Node.js 22 or newer. The workflow uses Node.js 24.

```bash
npm ci
npm start -- --locale en
```

The development server previews one locale at a time. Use `npm start` for Simplified Chinese. Run `npm run build` to generate both sites and their separate local search indexes. Then run `npm run serve` to check the language switcher, anchors and search results over HTTP. Chinese uses the site root. English uses `en/`.

To deploy under a subpath, set `DOCS_URL` to the origin and `DOCS_BASE_URL` to the path with leading and trailing slashes. In Git Bash, run the following command.

```bash
MSYS2_ENV_CONV_EXCL=DOCS_BASE_URL DOCS_URL=https://neige7.github.io DOCS_BASE_URL=/NeigeMobs/ npm run build
```

## GitHub Pages

[NeigeMobs Pages](../.github/workflows/pages.yml) runs on pushes to `main` and manual runs from `main`. Changes limited to `README.md`, `README.en.md`, `docs/**` and `.agents/skills/**` update Pages without requiring a plugin release.

1. The workflow checks the manual and skill references, builds both locales with Node.js 24 and derives the URL from the repository owner and name. It verifies the home pages, sample pages and search indexes, then publishes the contents of `build/` and `.nojekyll` to the separate `gh-pages` branch.
2. Once the branch exists, open **Settings → Pages → Build and deployment**, choose **Deploy from a branch**, select `gh-pages` and `/(root)`, then save. Rerun the workflow if needed.
3. Make further edits to the docs or source resources on `main`. The workflow checks the publishing source and requests a Pages build. Allow Actions to write to the publishing branch and trigger Pages builds.

## Maintain both languages

- Keep Chinese pages in this directory and matching English files in the [English content directory](i18n/en/docusaurus-plugin-content-docs/current/). Both locales share the IDs in [sidebars.js](sidebars.js). Link to relative `.md` files and use anchors that match the local headings. Update [Upgrading](i18n/en/docusaurus-plugin-content-docs/current/upgrading.md) in both languages for each release.
- The [home page](src/pages/index.js) uses Docusaurus `translate`. English strings live in [code.json](i18n/en/code.json), [navigation and footer files](i18n/en/docusaurus-theme-classic/) and [sidebar and example labels](i18n/en/docusaurus-plugin-content-docs/current.json). Both locales share the [home page](src/pages/index.module.css) and [site](src/css/custom.css) styles.
- The [catalog](scripts/catalog.js) maps bundled YAML directories to guide pages. The [generator](scripts/samples.js) creates both `samples/` directories during startup and build. To generate them separately, run `node scripts/samples.js`. In the manual, link to the [actual source file](../server-plugin/src/main/resources/mobs/sentry.yml). The site redirects each link to the localized example and preserves the original YAML and comments for comparison. Restart the development server after editing a sample.
- Run `python -B .agents/skills/neige-mobs/scripts/check_sources.py` at the repository root. Then run `npm run build` in `docs/` to check links, anchors and assets. Exclude `node_modules/`, `.docusaurus/`, both generated `samples/` directories and `build/` from commits.
