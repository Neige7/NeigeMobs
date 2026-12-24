const fs = require('node:fs');
const path = require('node:path');
const catalog = require('./catalog');
const english = require('../i18n/en/docusaurus-plugin-content-docs/current.json');

const docs = path.resolve(__dirname, '..');
const resources = 'server-plugin/src/main/resources/';
const links = new Map();

function generate() {
  for (const [id, [title, guide]] of Object.entries(catalog)) {
    const dir = path.resolve(docs, '..', resources, id);
    const files = fs.readdirSync(dir).filter(file => file.endsWith('.yml')).sort();
    if (!files.length) throw new Error('缺少随包示例 ' + id);
    const blocks = [];
    for (const file of files) {
      const name = id + '/' + file;
      const anchor = path.basename(file, '.yml');
      const yaml = fs.readFileSync(path.join(dir, file), 'utf8').replaceAll('\r\n', '\n').trimEnd();
      links.set(resources + name, './samples/' + id + '.md#' + anchor);
      blocks.push('## ' + anchor, '`' + name + '`', '```yaml\n' + yaml + '\n```');
    }
    write(id, title, guide, blocks, false);
    write(id, english['sidebar.manual.doc.' + title].message, guide, blocks, true);
  }
}

function write(id, title, guide, blocks, en) {
  const folder = path.join(docs, en ? 'i18n/en/docusaurus-plugin-content-docs/current/samples' : 'samples');
  fs.mkdirSync(folder, {recursive: true});
  const output = path.join(folder, id + '.md');
  const content = [
    '# ' + title,
    '[' + (en ? 'Usage guide' : '查看用法') + '](../' + guide + '.md)',
    en
      ? 'These files ship with NeigeMobs. Paths start at `plugins/NeigeMobs/`. The YAML keeps the original Chinese comments and messages. Check for existing IDs and file names before copying an example.'
      : '以下文件随 NeigeMobs 分发，路径相对 `plugins/NeigeMobs/`。复制前，请核对已有文件名和定义 ID，避免覆盖自己的配置。',
    ...blocks,
  ].join('\n\n') + '\n';
  if (!fs.existsSync(output) || fs.readFileSync(output, 'utf8') !== content) {
    fs.writeFileSync(output, content);
  }
}

// 仓库内保留可直接打开的源文件链接，网站按当前语言跳转到相应示例。
function sampleLinks() {
  return function visit(node) {
    if (node.type === 'link') {
      const source = node.url.replace(/^(?:\.\.\/)+/, '');
      if (links.has(source)) node.url = links.get(source);
    }
    node.children?.forEach(visit);
  };
}

if (require.main === module) generate();
module.exports = {generate, sampleLinks};
