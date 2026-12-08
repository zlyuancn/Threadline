import { createPinia, setActivePinia } from 'pinia';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiFailure } from '../api/client';
import type { AdminModule, ServerOverview } from '../api/types';
import { clockText, formatBytes, formatKb, formatUptime, levelClass, percent, pickableServers, rateText, usagePercent } from './serverAdmin';

const api = vi.hoisted(() => ({ overview: vi.fn() }));

vi.mock('../api', () => ({ adminApi: api }));

const { useServerAdminStore } = await import('./serverAdmin');

/** 一份够用的概览：只有 `modules` 与 `hostname` 是这几个用例关心的。 */
function overviewOf(hostname: string, modules: AdminModule[]): ServerOverview {
  return {
    collected_at: '2026-12-08T07:00:00.000Z',
    elapsed_ms: 12,
    system: { hostname },
    modules,
  } as unknown as ServerOverview;
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe('useServerAdminStore.load：换机器后的过期响应', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    api.overview.mockReset();
  });

  it('上一台机器的慢响应不能盖到新机器上', async () => {
    const store = useServerAdminStore();
    const slow = deferred<ServerOverview>();
    api.overview.mockImplementationOnce(() => slow.promise);

    const stale = store.load('srv_deva');
    // 换机器：deva 的请求还在路上（真机上要十几秒），devb 立刻就回来了。
    api.overview.mockResolvedValueOnce(
      overviewOf('devb', [{ id: 'containers', title: '容器', state: 'ready' } as AdminModule]),
    );
    await store.load('srv_devb');

    expect(store.overview?.system.hostname).toBe('devb');
    expect(store.modules.map((m) => m.id)).toEqual(['containers']);

    // deva 的响应现在才到：必须被丢掉。
    slow.resolve(overviewOf('deva', []));
    await stale;

    expect(store.overview?.system.hostname).toBe('devb');
    expect(store.modules.map((m) => m.id)).toEqual(['containers']);
  });

  it('上一台机器的失败不能写进新机器的 error / loading', async () => {
    const store = useServerAdminStore();
    const slow = deferred<ServerOverview>();
    api.overview.mockImplementationOnce(() => slow.promise);

    const stale = store.load('srv_deva');
    const pending = deferred<ServerOverview>();
    api.overview.mockImplementationOnce(() => pending.promise);
    const current = store.load('srv_devb');

    // deva 失败：不能把 devb 正在跑的那次 full 的 loading 提前清掉，也不能写 error。
    slow.reject(new ApiFailure(500, 'internal_error', '远端命令在 12 秒内没有结束'));
    await stale;

    expect(store.error).toBe('');
    expect(store.loading).toBe(true);

    pending.resolve(overviewOf('devb', [{ id: 'overview', title: '概览', state: 'ready' } as AdminModule]));
    await current;

    expect(store.loading).toBe(false);
    expect(store.error).toBe('');
    expect(store.modules.length).toBe(1);
  });

  it('同一台机器连点两次刷新：只有后发的那次算数', async () => {
    const store = useServerAdminStore();
    const first = deferred<ServerOverview>();
    api.overview.mockImplementationOnce(() => first.promise);
    const older = store.load('srv_devb');

    api.overview.mockResolvedValueOnce(
      overviewOf('devb-new', [{ id: 'overview', title: '概览', state: 'ready' } as AdminModule]),
    );
    await store.load('srv_devb');

    first.resolve(overviewOf('devb-old', []));
    await older;

    expect(store.overview?.system.hostname).toBe('devb-new');
    expect(store.modules.length).toBe(1);
  });
});

describe('formatBytes', () => {
  it('keeps bytes as integers', () => {
    expect(formatBytes(512)).toBe('512 B');
  });

  it('steps up units at 1024', () => {
    expect(formatBytes(1024)).toBe('1.0 KB');
    expect(formatBytes(1536)).toBe('1.5 KB');
    expect(formatBytes(1024 * 1024 * 3)).toBe('3.0 MB');
    expect(formatBytes(1024 ** 4)).toBe('1.0 TB');
  });

  it('treats missing or negative values as zero', () => {
    expect(formatBytes(0)).toBe('0 B');
    expect(formatBytes(-1)).toBe('0 B');
    expect(formatBytes(Number.NaN)).toBe('0 B');
  });
});

describe('formatKb / rateText', () => {
  it('converts meminfo kilobytes to readable size', () => {
    expect(formatKb(16 * 1024 * 1024)).toBe('16.0 GB');
  });

  it('prints zero rate instead of an empty cell', () => {
    expect(rateText(0)).toBe('0 B/s');
    expect(rateText(2048)).toBe('2.00 KB/s');
  });
});

describe('formatUptime', () => {
  it('keeps seconds so the number visibly ticks every second', () => {
    expect(formatUptime(3 * 86400 + 4 * 3600 + 59)).toBe('3 天 4 小时 0 分 59 秒');
  });

  it('falls back to hours then minutes', () => {
    expect(formatUptime(3600 * 5 + 60)).toBe('5 小时 1 分 0 秒');
    expect(formatUptime(90)).toBe('1 分 30 秒');
  });

  it('shows a dash when unknown', () => {
    expect(formatUptime(0)).toBe('—');
    expect(formatUptime(Number.NaN)).toBe('—');
  });
});

describe('percent helpers', () => {
  it('clamps and rounds', () => {
    expect(percent(34.567)).toBe(34.6);
    expect(percent(-5)).toBe(0);
    expect(percent(180)).toBe(100);
    expect(percent(Number.NaN)).toBe(0);
  });

  it('computes usage without dividing by zero', () => {
    expect(usagePercent(50, 100)).toBe(50);
    expect(usagePercent(5, 0)).toBe(0);
  });

  it('maps levels to the shared thresholds', () => {
    expect(levelClass(10)).toBe('is-ok');
    expect(levelClass(75)).toBe('is-warn');
    expect(levelClass(95)).toBe('is-bad');
  });
});

describe('clockText', () => {
  it('formats an iso timestamp to local hh:mm:ss', () => {
    const text = clockText('2026-11-16T06:07:08.000Z');
    expect(text).toMatch(/^\d{2}:\d{2}:\d{2}$/);
  });

  it('returns the input when unparsable', () => {
    expect(clockText('not-a-date')).toBe('not-a-date');
  });
});

describe('pickableServers', () => {
  const servers = [
    { id: 'deva', name: 'deva', host: '192.168.28.98' },
    { id: 'local', name: '本机', host: '127.0.0.1', kind: 'local' },
    { id: 'devb', name: 'devb', host: '10.0.0.5' },
  ];

  it('drops the built-in local entry', () => {
    expect(pickableServers(servers).map((s) => s.id)).toEqual(['deva', 'devb']);
  });

  it('keeps the caller order given by the sidebar', () => {
    const reordered = [servers[2], servers[0], servers[1]];
    expect(pickableServers(reordered).map((s) => s.id)).toEqual(['devb', 'deva']);
  });

  it('filters by name or host, ignoring case and surrounding spaces', () => {
    expect(pickableServers(servers, ' DEV ').map((s) => s.id)).toEqual(['deva', 'devb']);
    expect(pickableServers(servers, '10.0.0').map((s) => s.id)).toEqual(['devb']);
    expect(pickableServers(servers, '192.168').map((s) => s.id)).toEqual(['deva']);
  });

  it('returns every ssh server for a blank keyword', () => {
    expect(pickableServers(servers, '   ').map((s) => s.id)).toEqual(['deva', 'devb']);
  });
});
