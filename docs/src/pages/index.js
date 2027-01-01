import React, {useState} from 'react';
import {translate} from '@docusaurus/Translate';
import Link from '@docusaurus/Link';
import useBaseUrl from '@docusaurus/useBaseUrl';
import Layout from '@theme/Layout';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import styles from './index.module.css';

const sponsors = [
  ['ki', 2200],
  ['11', 500],
  ['fake', 426],
  ['今夕', 100],
  ['扎啤奶蛙', 100],
  ['云', 100],
  ['午夜', 100],
  ['枕头', 100],
  ['绝世嘉豪', 100],
];

const sections = [
  [translate({message: '开始使用'}), [
    [translate({message: '安装与启动'}), 'getting-started'],
    [translate({message: '版本与依赖'}), 'compatibility-1201'],
    [translate({message: '制作第一个生物'}), 'first-mob'],
    [translate({message: '配置实例'}), 'recipes'],
  ]],
  [translate({message: '生物与刷新'}), [
    [translate({message: '生物类型'}), 'mob-types'],
    [translate({message: '属性与等级'}), 'attributes-and-levels'],
    [translate({message: 'AI 目标'}), 'ai-goals'],
    [translate({message: '首领与随从'}), 'bosses'],
    [translate({message: '刷怪点'}), 'spawning'],
    [translate({message: '装备与掉落'}), 'loot'],
  ]],
  [translate({message: '技能与战斗'}), [
    [translate({message: '技能系统'}), 'skill-system'],
    [translate({message: '战斗事件'}), 'combat-events'],
    [translate({message: '条件与目标'}), 'conditions-and-targets'],
    [translate({message: '状态与变量'}), 'state-and-variables'],
    [translate({message: 'JavaScript 脚本'}), 'javascript'],
    [translate({message: '客户端表现'}), 'client-effects'],
  ]],
  [translate({message: '开发与维护'}), [
    [translate({message: '服务端 API'}), 'server-api'],
    [translate({message: '升级与迁移'}), 'upgrading'],
    [translate({message: '排查问题'}), 'troubleshooting'],
    [translate({message: '源码导读'}), 'source-guide'],
  ]],
];

const example = [
  [translate({message: '召唤'}), translate({message: '在全新安装的服务器上执行召唤命令。哨狼有 40 点生命，受伤时会检查是否首次降至半血。'}), '/neigemobs spawn ruins:sentry', 'mobs/sentry'],
  [translate({message: '半血'}), translate({message: '生命从 20 点以上降至 20 点或更低时，哨狼进入第二阶段。它获得 4 点吸收生命，并提醒正在追踪它的玩家。'}), 'ruins:last-stand', 'skills/last-stand'],
  [translate({message: '死亡掉落'}), translate({message: '哨狼死亡后，补给表只抽取一次。它有一半概率额外掉落 1 点经验，另一半不追加奖励。原版经验保留。'}), 'ruins:supplies', 'drop-tables/sentry'],
];

function Sentry() {
  const [step, select] = useState(0);
  const [, detail, command, file] = example[step];
  return (
    <section className={styles.example} aria-labelledby="sentry">
      <div className={styles.inner}>
        <div>
          <span className={styles.eyebrow}>{translate({message: '随包示例'})}</span>
          <h2 id="sentry">{translate({message: '哨狼'})}</h2>
          <div className={styles.choices} role="group" aria-label={translate({message: '查看哨狼的各个阶段'})}>
            {example.map(([name], i) => (
              <button key={name} type="button" aria-pressed={step === i} onClick={() => select(i)}>{name}</button>
            ))}
          </div>
        </div>
        <div className={styles.detail} aria-live="polite">
          <code dir="ltr">{command}</code>
          <p>{detail}</p>
          <Link to={'/samples/' + file.replace('/', '/#')} title={translate({message: '查看对应的 YAML 文件'})}>
            {file}.yml <span aria-hidden="true">→</span>
          </Link>
        </div>
      </div>
    </section>
  );
}

export default function Home() {
  const {siteConfig} = useDocusaurusContext();
  const sponsorTitle = translate({message: '赞助致谢'});
  const description = translate({message: '用 YAML 定义 Minecraft 生物、技能和掉落，用 JavaScript 按战况调整行为。服务端负责战斗结算，玩家按需安装客户端 Mod。'});
  return (
    <Layout title={translate({message: '使用手册'})} description={description}>
      <main>
        <section className={styles.hero}>
          <img className={styles.scene} src={useBaseUrl('/img/ridge.svg')} alt="" width="840" height="480"/>
          <div className={styles.inner}>
            <div className={styles.intro}>
              <span className={styles.eyebrow}>MINECRAFT　/　v{siteConfig.customFields.version}</span>
              <h1>Neige<span>Mobs</span></h1>
              <p>{description}</p>
              <div className={styles.actions}>
                <Link to="/getting-started/">{translate({message: '安装与启动'})} <span aria-hidden="true">→</span></Link>
                <Link to="/first-mob/">{translate({message: '制作第一个生物'})}</Link>
              </div>
              <div className={styles.versions}>
                <Link to="/compatibility-1201/">{translate({message: '26.3 Paper / Folia 与 1.20.1 Paper 版本对照'})}</Link>
                <a href="#sponsors">{sponsorTitle}</a>
              </div>
            </div>
          </div>
        </section>
        <Sentry/>
        <section className={styles.guide} aria-labelledby="manual">
          <div className={styles.inner}>
            <h2 id="manual">{translate({message: '查阅手册'})}</h2>
            <div className={styles.sections}>
              {sections.map(([title, links]) => (
                <section key={title}>
                  <h3>{title}</h3>
                  <ul>
                    {links.map(([name, id]) => <li key={id}><Link to={'/' + id + '/'}>{name}</Link></li>)}
                  </ul>
                </section>
              ))}
            </div>
            <div className={styles.community}>
              <p>{translate({message: '使用问题可让自己的 Agent 加载项目 Skill，并结合源码回答。'})}{' '}
                <Link to="/source-guide/">{translate({message: '查看用法'})} →</Link>
              </p>
              <span>{translate({message: '交流 QQ 群'})} <strong>1136761585</strong></span>
            </div>
          </div>
        </section>
        <section className={styles.sponsors} aria-labelledby="sponsors">
          <div className={styles.inner}>
            <h2 id="sponsors">{sponsorTitle}</h2>
            <p>{translate({message: '感谢以下朋友的慷慨捐赠！每笔捐赠同时支持 NeigeEngine、NeigeMobs、NeigeDungeon 和 NeigeAttribute 的开发与维护。'})}</p>
            <dl>
              {sponsors.map(([sponsor, amount]) => <div key={sponsor}>
                <dt>{sponsor}</dt>
                <dd>{translate({message: '{amount} 元'}, {amount: String(amount)})}</dd>
              </div>)}
            </dl>
            <Link className="button button--outline button--primary" href="https://ifdian.net/a/Neige">
              {translate({message: '在爱发电支持 Neige'})} <span aria-hidden="true">↗</span>
            </Link>
          </div>
        </section>
      </main>
    </Layout>
  );
}
