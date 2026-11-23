import { describe, expect, it } from 'vitest';
import { buildEndpoints, draftFromEndpoints, emptyEndpoints, hasInvalidPort } from './endpoints';

describe('server endpoints', () => {
  it('both empty means "no entries" (old config: both modes use host:port)', () => {
    expect(buildEndpoints(emptyEndpoints())).toEqual([]);
  });

  it('keeps only the side that has a host, trimmed', () => {
    // 只填一条时另一边**没有入口**（核心会报错，不回退到 host:port）——这里如实折出来。
    const built = buildEndpoints({
      lan_host: '  192.168.1.10 ',
      lan_port: 22,
      wan_host: '   ',
      wan_port: 30222,
    });
    expect(built).toEqual([{ kind: 'lan', host: '192.168.1.10', port: 22 }]);
  });

  it('carries both sides with their own ports', () => {
    const built = buildEndpoints({
      lan_host: '192.168.1.10',
      lan_port: 22,
      wan_host: '203.0.113.7',
      wan_port: 30222,
    });
    expect(built).toEqual([
      { kind: 'lan', host: '192.168.1.10', port: 22 },
      { kind: 'wan', host: '203.0.113.7', port: 30222 },
    ]);
  });

  it('round-trips through the form without inventing a missing side', () => {
    const draft = draftFromEndpoints([
      { kind: 'wan', host: '203.0.113.7', port: 30222 },
    ]);
    expect(draft).toMatchObject({ lan_host: '', wan_host: '203.0.113.7', wan_port: 30222 });
    expect(draftFromEndpoints([])).toEqual(emptyEndpoints());
    expect(draftFromEndpoints(undefined)).toEqual(emptyEndpoints());
  });

  it('rejects only ports that are actually invalid', () => {
    expect(hasInvalidPort([])).toBe(false);
    expect(hasInvalidPort([{ kind: 'lan', host: 'h', port: 65535 }])).toBe(false);
    expect(hasInvalidPort([{ kind: 'lan', host: 'h', port: 0 }])).toBe(true);
    expect(hasInvalidPort([{ kind: 'wan', host: 'h', port: 70000 }])).toBe(true);
  });
});
