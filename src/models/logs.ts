// 日志页的展示口径：来源切换与文件命名只在这里翻译。
//
// 文件名是两份不同规则的产物：
// - 核心：`core-<本地日期>.log`，按天切，保留 7 天；
// - 助手：`agent.log` + `.1` + `.2`，按 1 MB 轮转。
// 界面不拼路径、不解析时间戳，只把文件名换成「今天 / 上一份」这类人话。

export type LogSource = 'core' | 'agent';

/** 来源的中文名（切换按钮与提示共用）。 */
export function sourceLabel(source: LogSource): string {
  return source === 'core' ? '核心' : '助手';
}

/** 来源一句话说明：为什么会有多个文件。 */
export function sourceHint(source: LogSource): string {
  return source === 'core'
    ? '核心按本地日期落盘，保留最近 7 天。'
    : '助手按 1 MB 轮转，保留当前与上两份。';
}

/** 本地日期 `YYYY-MM-DD`。不要用 `toISOString()`：那是 UTC，跨时区会差一天。 */
export function todayText(now = new Date()): string {
  const year = now.getFullYear();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/**
 * 下拉里的一行：核心显示日期（今天特别标注），助手显示「当前 / 上一份 / 上上份」。
 *
 * 不认识的文件名原样返回——清单来自助手，正常情况下不会出现；
 * 真出现了也该让人看到它叫什么，而不是显示一个空白选项。
 */
export function fileLabel(source: LogSource, name: string, today = todayText()): string {
  if (source === 'agent') {
    if (name === 'agent.log') {
      return '当前（agent.log）';
    }
    if (name === 'agent.log.1') {
      return '上一份（agent.log.1）';
    }
    if (name === 'agent.log.2') {
      return '上上份（agent.log.2）';
    }
    return name;
  }
  const date = name.replace(/^core-/, '').replace(/\.log$/, '');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    return name;
  }
  return date === today ? `今天（${date}）` : date;
}

/** 该来源没有文件时的占位文案。 */
export function emptyText(source: LogSource): string {
  return source === 'core'
    ? '（暂无核心日志：服务还没在这个数据目录里启动过，或日志已过保留期）'
    : '（暂无助手日志：还没有触发过托盘动作，或日志目录不可写）';
}

/** 底部那行口径提示里「正在看哪一份」。 */
export function viewingText(source: LogSource, name: string): string {
  return name ? `${sourceLabel(source)}日志 · ${name}` : sourceLabel(source);
}
