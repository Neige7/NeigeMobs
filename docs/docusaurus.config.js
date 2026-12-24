const {themes} = require('prism-react-renderer');
const {generate, sampleLinks} = require('./scripts/samples');
const {manual} = require('./sidebars');
const {version} = require('./scripts/version');

generate();
// 只构建侧栏列出的手册与随包示例。
const include = manual.flatMap(group => group.items.map(id => id + '.md'));
const siteIcon = 'img/sentry.svg';
const repositoryUrl = 'https://github.com/Neige7/NeigeMobs';

/** @type {import('@docusaurus/types').Config} */
module.exports = {
  title: 'NeigeMobs',
  tagline: 'NeigeMobs · Minecraft',
  favicon: siteIcon,
  url: process.env.DOCS_URL || 'http://localhost:3000',
  baseUrl: process.env.DOCS_BASE_URL || '/',
  trailingSlash: true,
  onBrokenLinks: 'throw',
  onBrokenAnchors: 'throw',
  markdown: {format: 'detect', hooks: {onBrokenMarkdownLinks: 'throw'}},
  i18n: {
    defaultLocale: 'zh-Hans',
    locales: ['zh-Hans', 'en'],
    localeConfigs: {
      'zh-Hans': {label: '简体中文'},
      en: {label: 'English'},
    },
  },
  customFields: {version, repositoryUrl},
  presets: [['classic', {
    blog: false,
    docs: {
      path: '.',
      include,
      routeBasePath: '/',
      sidebarPath: require.resolve('./sidebars.js'),
      beforeDefaultRemarkPlugins: [sampleLinks],
    },
    theme: {customCss: require.resolve('./src/css/custom.css')},
    sitemap: process.env.DOCS_URL ? {} : false,
  }]],
  themes: [[require.resolve('@easyops-cn/docusaurus-search-local'), {
    hashed: false, language: ['zh', 'en'], indexBlog: false, docsRouteBasePath: '/',
    highlightSearchTermsOnTargetPage: true, explicitSearchResultPath: true,
  }]],
  themeConfig: {
    colorMode: {respectPrefersColorScheme: true},
    docs: {sidebar: {autoCollapseCategories: true, hideable: true}},
    navbar: {
      title: 'NeigeMobs',
      logo: {alt: '', src: siteIcon},
      items: [
        {type: 'doc', docId: 'getting-started', label: '使用手册'},
        {type: 'doc', docId: 'recipes', label: '配置实例'},
        {type: 'doc', docId: 'server-api', label: '开发接口'},
        {type: 'doc', docId: 'upgrading', label: 'v' + version, position: 'right'},
        {href: repositoryUrl, label: 'GitHub', position: 'right'},
        {type: 'localeDropdown', position: 'right'},
        {type: 'search', position: 'right'},
      ],
    },
    footer: {
      links: [
        {label: '版本对照', to: '/compatibility-1201/'},
        {label: '升级指南', to: '/upgrading/'},
        {label: '排查问题', to: '/troubleshooting/'},
        {label: '源码导读', to: '/source-guide/'},
      ],
      copyright: 'NeigeMobs · ' + version,
    },
    prism: {theme: themes.github, darkTheme: themes.vsDark, additionalLanguages: ['java', 'yaml', 'bash', 'groovy', 'sql', 'properties', 'powershell']},
  },
};
