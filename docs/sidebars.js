const catalog = require('./scripts/catalog');
const group = (label, items) => ({type: 'category', label, items});

module.exports = {
  manual: [
    group('开始使用', [
      'getting-started', 'compatibility-1201', 'first-mob', 'recipes',
    ]),
    group('生物与刷新', [
      'mob-types', 'attributes-and-levels', 'ai-goals', 'bosses', 'spawning', 'loot',
    ]),
    group('技能与战斗', [
      'skill-system', 'combat-events', 'conditions-and-targets', 'state-and-variables',
      'javascript', 'client-effects',
    ]),
    group('开发与维护', [
      'server-api', 'upgrading', 'troubleshooting', 'source-guide',
    ]),
    group('随包示例原文', Object.keys(catalog).map(id => 'samples/' + id)),
  ],
};
