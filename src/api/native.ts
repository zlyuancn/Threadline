// 桌面壳能力（只有 Tauri 环境可用）。浏览器里打开时这些调用会明确失败，
// 而不是静默什么都不做。

import { invoke } from '@tauri-apps/api/core';
import { readHideOnLaunch } from '../models/desktopPrefs';

export function isTauri(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window;
}

/** 通过唤醒入口 `tl.exe` 把核心拉起来（核心已退出后 HTTP 不可用，只能走这条路）。 */
export async function startCore(): Promise<void> {
  if (!isTauri()) {
    throw new Error('启动服务只能在桌面程序里使用；浏览器模式请直接运行 tl.exe');
  }
  await invoke('start_core');
}

/**
 * 重新读取 `control.json` 并注入 `window.__THREADLINE__`。
 * 核心每次启动都会轮换 token，拉起来之后必须重新注入，否则旧 token 会被 401。
 */
/**
 * 由助手弹一次 UAC，以管理员身份跑 `tl-core --autostart on|off`。
 * 核心以用户身份运行时改不了 per-machine 任务计划，这是唯一路径。
 */
export async function setAutostartElevated(enabled: boolean): Promise<void> {
  if (!isTauri()) {
    throw new Error('提权只能在桌面程序里进行');
  }
  await invoke('set_autostart_elevated', { enabled });
}

export interface KnownHostLookup {
  found: boolean;
  hashed: boolean;
  fingerprint: string | null;
}

/** 读一次核心状态（与托盘同一判据，由 agent 的探活线程维护）。 */
export async function coreState(): Promise<boolean | null> {
  if (!isTauri()) {
    return null;
  }
  try {
    return await invoke<boolean>('core_state');
  } catch {
    return null;
  }
}

/**
 * 订阅核心状态变化。托盘与面板在同一进程里，状态由 agent 单点维护并推给 WebView，
 * 两边不会再各判一次而出现不一致。
 */
export async function onCoreStateChange(
  handler: (alive: boolean) => void,
): Promise<() => void> {
  if (!isTauri()) {
    return () => {};
  }
  const { listen } = await import('@tauri-apps/api/event');
  const unlisten = await listen<boolean>('core-state', (event) => handler(event.payload));
  return unlisten;
}

/** 查本机 `~/.ssh/known_hosts` 对某台主机的记录，作为确认指纹时的参照物。 */
export async function knownHostsFingerprint(
  host: string,
  port: number,
): Promise<KnownHostLookup> {
  if (!isTauri()) {
    return { found: false, hashed: false, fingerprint: null };
  }
  try {
    return await invoke<KnownHostLookup>('known_hosts_fingerprint', { host, port });
  } catch {
    return { found: false, hashed: false, fingerprint: null };
  }
}

/** 读取本机 `~/.ssh` 下的私钥内容（仅当用户点"导入"时调用）。 */
export async function readLocalPrivateKey(name?: string): Promise<{ path: string; pem: string }> {
  if (!isTauri()) {
    throw new Error('读取本机私钥只能在桌面程序里进行');
  }
  return await invoke<{ path: string; pem: string }>('read_local_private_key', {
    name: name ?? null,
  });
}

/** 让 Windows 标题栏跟随主题配色（Windows 11 起生效，Win10 会忽略）。 */
export async function setWindowCaption(caption: string, text: string): Promise<void> {
  if (!isTauri()) {
    return;
  }
  try {
    await invoke('set_window_caption', { caption, text });
  } catch {
    // 系统不支持时静默忽略，界面不该因此报错。
  }
}

/** 列出 `~/.ssh` 下可用的私钥文件（多把时让用户选）。 */
export async function listSshKeys(): Promise<{ name: string; path: string }[]> {
  if (!isTauri()) {
    return [];
  }
  try {
    return await invoke<{ name: string; path: string }[]>('list_local_private_keys');
  } catch {
    return [];
  }
}

/**
 * 主动拉取发现契约并写入 `window.__THREADLINE__`。
 *
 * **不要依赖 agent 的 eval 注入**：页面刷新（F5）会把注入的全局变量抹掉，
 * 于是所有请求退回到没有 baseUrl 的状态，界面就显示「核心不可达」。
 * 这里每次加载都自己取一次。
 */
export async function refreshBootstrap(): Promise<boolean> {
  if (!isTauri()) {
    return false;
  }
  try {
    const snapshot = await invoke<{ baseUrl: string; token: string } | null>(
      'bootstrap_snapshot',
    );
    if (!snapshot) {
      window.__THREADLINE__ = undefined;
      return false;
    }
    window.__THREADLINE__ = { baseUrl: snapshot.baseUrl, token: snapshot.token };
    return true;
  } catch {
    return false;
  }
}

/**
 * 用系统默认浏览器打开本机转发出来的地址。
 * 浏览器调试环境退化成新标签页——这两个场景的意图是一样的。
 */
export async function openExternal(url: string): Promise<void> {
  if (!isTauri()) {
    window.open(url, '_blank', 'noopener');
    return;
  }
  await invoke('open_external', { url });
}

/**
 * 收起主窗口（托盘图标仍在，热键可再唤出）。
 *
 * 走 Agent 的 `hide_window` 命令，而不是 `getCurrentWindow().hide()`：
 * WebView 侧调窗口 API 需要额外授权 `core:window:allow-hide`，权限没开时
 * Promise 会 reject——上一版把它吞掉了，于是"开关打开了但点了没反应"。
 */
export async function hideWindow(): Promise<void> {
  if (!isTauri()) {
    return;
  }
  try {
    await invoke('hide_window');
  } catch (error) {
    // 收不起来不是致命问题，但不能静默：否则又是一个"点了没反应"。
    console.warn('[threadline] 收起窗口失败', error);
  }
}

/**
 * 点开一个转发地址：先交给系统浏览器，再按偏好决定要不要把自己收起来。
 *
 * 只给"应用磁贴"用。设置页里的「打开发布页」不走这条——那里没有"切走去干活"的语义。
 */
export async function openForwardUrl(url: string): Promise<void> {
  await openExternal(url);
  if (readHideOnLaunch()) {
    await hideWindow();
  }
}

export interface DataDirStatus {
  path: string;
  writable: boolean;
}

/** 配置目录是否可写；不可写时界面要先提示，而不是等保存失败。 */
export async function getDataDirStatus(): Promise<DataDirStatus | null> {
  if (!isTauri()) {
    return null;
  }
  try {
    return await invoke<DataDirStatus>('data_dir_status');
  } catch {
    return null;
  }
}

/** 弹一次 UAC，把配置目录的修改权限补给当前用户。 */
export async function fixDataDirAcl(): Promise<string> {
  return invoke<string>('fix_data_dir_acl');
}

/**
 * 按"是否开机自启"同步用户级登录启动项（HKCU\...\Run）。
 *
 * 开机自启只保证核心（SYSTEM 任务）在登录前起来；登录后的托盘需要这一条。
 * 由助手自己写：HKCU 是每用户的，SYSTEM 进程写不到用户的 hive。
 */
export async function syncLogonEntry(enabled: boolean): Promise<string> {
  if (!isTauri()) {
    return '';
  }
  return invoke<string>('sync_logon_entry', { enabled });
}

/**
 * 提权写一次 hosts（UAC）。
 *
 * `POST /hosts/sync` 返回 409（需要提权）后调用；成功与否以 Core 重新拉取的
 * `GET /hosts` 为准，不靠这里猜。
 */
export async function syncHostsElevated(): Promise<void> {
  if (!isTauri()) {
    throw new Error('写入 hosts 只能在桌面程序里进行');
  }
  await invoke('sync_hosts');
}

export interface ImportedIcon {
  mime: string;
  base64: string;
}

/**
 * 下载远程图标的原始字节。
 *
 * 不走 WebView 的 fetch/canvas：跨域图片会把 canvas 污染，`toDataURL` 直接抛错。
 * 桌面程序里由 Agent 下载；浏览器预览时退化成普通 fetch（可能受 CORS 限制）。
 */
export async function importIcon(url: string): Promise<ImportedIcon> {
  if (!isTauri()) {
    const response = await fetch(url);
    if (!response.ok) {
      throw new Error(`下载图标失败：HTTP ${response.status}`);
    }
    const blob = await response.blob();
    const base64 = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result).split(',')[1] ?? '');
      reader.onerror = () => reject(new Error('读取图标失败'));
      reader.readAsDataURL(blob);
    });
    return { mime: blob.type || 'image/png', base64 };
  }
  return invoke<ImportedIcon>('import_icon', { url });
}

export interface ProxyReport {
  ok: boolean;
  applied: string[];
  enabled: boolean | null;
  pac: boolean | null;
  message: string | null;
}

/**
 * 让 Agent（登录用户身份）按 reconcile 规则改写 `ProxyOverride` 并广播。
 *
 * `desired` / `managed` 从 `GET /hosts` 的 `proxy` 字段取；返回值转成
 * `ProxySyncResult` 回报 Core，管理集以它为准。
 */
export async function syncProxyOverride(
  desired: string[],
  managed: string[],
): Promise<ProxyReport> {
  if (!isTauri()) {
    throw new Error('代理例外只能在桌面程序里同步');
  }
  return invoke<ProxyReport>('sync_proxy_override', { desired, managed });
}

export interface InstallCertResult {
  ok: boolean;
  code: number | null;
  message: string | null;
}

/**
 * 把网关根证书装进当前用户根存储。
 *
 * 会弹 **Windows 系统安全警告**——调用前必须先让用户确认；用户点「否」时
 * `ok=false`、`code` 为 certutil 的退出码。
 *
 * `thumbprintSha1` 传 `GatewayCaStatus.thumbprint_sha1`：Agent 装完会查库确认，
 * 不只看退出码（退出码 0 但没进库的环境存在）。
 */
export async function installGatewayCa(
  thumbprintSha1?: string | null,
): Promise<InstallCertResult> {
  if (!isTauri()) {
    throw new Error('安装证书只能在桌面程序里进行');
  }
  return invoke<InstallCertResult>('install_gateway_ca', {
    thumbprintSha1: thumbprintSha1 ?? null,
  });
}

/**
 * 查当前用户根库里有没有这张根（Core 是 SYSTEM 时查不到）。
 *
 * 必须传 **SHA-1**：`certutil -store Root` 按 SHA-1 匹配，传 SHA-256 会 NOT_FOUND。
 */
export async function gatewayCaTrust(thumbprintSha1: string): Promise<boolean> {
  if (!isTauri()) {
    return false;
  }
  try {
    return await invoke<boolean>('gateway_ca_trust', { thumbprintSha1 });
  } catch {
    return false;
  }
}

/** 导出根证书 PEM：无可见桌面会话时装不了，退化成让用户自己导入。 */
export async function exportGatewayCa(): Promise<string | null> {
  if (!isTauri()) {
    return null;
  }
  try {
    return await invoke<string>('export_gateway_ca');
  } catch {
    return null;
  }
}

/* ───────────── 配置包：系统文件对话框 ───────────── */

/**
 * base64 转换留在这里而不复用 `models/migration`：
 * api 层不依赖 models 层（分层由 msocheck 守着），而且只有这两个函数。
 */
function toBase64(data: Uint8Array): string {
  let binary = '';
  const step = 0x8000;
  for (let i = 0; i < data.length; i += step) {
    binary += String.fromCharCode(...data.subarray(i, i + step));
  }
  return btoa(binary);
}

function fromBase64(text: string): Uint8Array {
  const binary = atob(text);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

/**
 * 导出配置包：弹系统保存对话框，返回用户选定的路径；取消或被拒时返回 null。
 *
 * 之前用 `<a download>`：Tauri 里它是静默下载，文件落进默认下载目录，
 * 用户既看不到落点也没得选。分享配置必须让人知道存哪。
 */
export async function saveProfilePackage(
  bytes: Uint8Array,
  defaultName: string,
  /** 包扩展名（当前为 `tlmobile`）；决定系统对话框的文件过滤项。 */
  extension = 'threadline',
): Promise<string | null> {
  if (!isTauri()) {
    return null;
  }
  return invoke<string | null>('save_profile_package', {
    bytesBase64: toBase64(bytes),
    defaultName,
    extension,
  });
}

/** 导入配置包：弹系统打开对话框，读回文件名与内容；取消时返回 null。 */
export async function openProfilePackage(extension = 'threadline'): Promise<{
  name: string;
  bytes: Uint8Array;
} | null> {
  if (!isTauri()) {
    return null;
  }
  const picked = await invoke<{ name: string; data: string } | null>(
    'open_profile_package',
    { extension },
  );
  if (!picked) {
    return null;
  }
  return { name: picked.name, bytes: fromBase64(picked.data) };
}

/* ───────────── 日志页 ───────────── */

export interface LogFiles {
  /** 核心日志，日期降序（最新在前）。 */
  core: string[];
  /** 助手日志，新→旧。 */
  agent: string[];
}

export interface LogTail {
  lines: string[];
  truncated: boolean;
}

/**
 * 列日志文件清单（核心 7 天 + 助手 3 份）。
 *
 * 由助手直接读 `<data-dir>/logs`，不走核心 `/logs`：核心起不来时
 * 最需要日志，而那时它的 HTTP 接口是死的。
 */
export async function listLogFiles(): Promise<LogFiles> {
  if (!isTauri()) {
    return { core: [], agent: [] };
  }
  return invoke<LogFiles>('list_log_files');
}

/** 读一份日志的尾部；名字只能是清单里的那些（Rust 侧会再校验一遍）。 */
export async function readLogFile(name: string, tail = 200): Promise<LogTail> {
  if (!isTauri()) {
    throw new Error('读日志文件只能在桌面程序里进行');
  }
  return invoke<LogTail>('read_log_file', { name, tail });
}

/** 一键导出：把保留的核心与助手日志合并成一个文本文件；取消返回 null。 */
export async function exportLogs(): Promise<string | null> {
  if (!isTauri()) {
    return null;
  }
  return invoke<string | null>('export_logs');
}

/* ───────────── 检查更新 / 主动升级 ───────────── */

export interface UpdateInfo {
  /** 当前运行的版本 */
  current: string;
  /** GitHub Releases 上的最新版本（已去掉 `v`） */
  latest: string;
  available: boolean;
  /** Release 正文（Markdown 原文） */
  notes: string;
  /** 安装包下载地址；没有对应资产时为空串 */
  url: string;
  size: number;
  /** 当前是否安装版：开发态为 false，只能跳下载页 */
  installable: boolean;
}

/** 查最新版本。网络不通会抛错，调用方决定是否静默。 */
export async function checkUpdate(): Promise<UpdateInfo> {
  return invoke<UpdateInfo>('check_update');
}

/** 下载安装包到临时目录，返回落地路径。进度走 `update:progress` 事件。 */
export async function downloadUpdate(url: string, version: string): Promise<string> {
  return invoke<string>('download_update', { url, version });
}

/** 启动安装器并让应用退出（退出由 Rust 侧延迟执行）。 */
export async function installUpdate(path: string): Promise<void> {
  await invoke('install_update', { path });
}

/**
 * 订阅「窗口被显示」：托盘点击、全局热键、再次双击启动都会触发。
 *
 * 常驻托盘的应用每次唤起都该回到默认页，界面收到后重置当前 tab。
 */
export async function onWindowShown(handler: () => void): Promise<() => void> {
  if (!isTauri()) {
    return () => undefined;
  }
  const { listen } = await import('@tauri-apps/api/event');
  return listen('window:shown', () => handler());
}

/**
 * 订阅窗口焦点变化。
 *
 * 用来判断"用户现在到底有没有在看"：面板被热键收起、最小化、或切到别的窗口时
 * 都会收到 `focused=false`。**不要只靠 `document.hidden`**——Tauri 隐藏窗口只是
 * 把 HWND 藏起来，WebView 不一定会发 `visibilitychange`，后台任务会一直空转。
 */
export async function onWindowFocusChange(
  handler: (focused: boolean) => void,
): Promise<() => void> {
  if (!isTauri()) {
    return () => undefined;
  }
  try {
    const { getCurrentWindow } = await import('@tauri-apps/api/window');
    return await getCurrentWindow().onFocusChanged(({ payload }) => handler(payload));
  } catch {
    // 订阅失败不该影响页面：最坏情况退化成"一直按可见处理"。
    return () => undefined;
  }
}

/**
 * 订阅下载进度（已下载字节 / 总字节），返回取消订阅函数。
 *
 * 事件名与 Rust 侧 `app.emit("update:progress", (written, total))` 对齐。
 */
export async function onUpdateProgress(
  handler: (downloaded: number, total: number) => void,
): Promise<() => void> {
  if (!isTauri()) {
    return () => undefined;
  }
  const { listen } = await import('@tauri-apps/api/event');
  const unlisten = await listen<[number, number]>('update:progress', (event) => {
    handler(event.payload[0], event.payload[1]);
  });
  return unlisten;
}
