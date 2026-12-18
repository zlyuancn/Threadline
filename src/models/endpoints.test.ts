import { describe, expect, it } from 'vitest';
import {
  buildEndpoints,
  draftFromEndpoints,
  emptyEndpoints,
  hasInvalidPort,
  primaryEndpoint,
  currentEndpointAddress,
} from './endpoints';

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

  it('fills both sides from host:port for old configs without endpoints', () => {
    const draft = draftFromEndpoints([], '192.168.1.10', 2222);
    expect(draft).toEqual({
      lan_host: '192.168.1.10',
      lan_port: 2222,
      wan_host: '192.168.1.10',
      wan_port: 2222,
    });
  });

  it('derives host:port from the first filled side', () => {
    expect(primaryEndpoint(emptyEndpoints())).toBeNull();
    expect(
      primaryEndpoint({ lan_host: '', lan_port: 22, wan_host: '203.0.113.7', wan_port: 30222 }),
    ).toEqual({ kind: 'wan', host: '203.0.113.7', port: 30222 });
  });

  it('rejects only ports that are actually invalid', () => {
    expect(hasInvalidPort([])).toBe(false);
    expect(hasInvalidPort([{ kind: 'lan', host: 'h', port: 65535 }])).toBe(false);
    expect(hasInvalidPort([{ kind: 'lan', host: 'h', port: 0 }])).toBe(true);
    expect(hasInvalidPort([{ kind: 'wan', host: 'h', port: 70000 }])).toBe(true);
  });

  it('picks the address for the current mode', () => {
    const server = {
      host: '10.0.0.1',
      port: 22,
      endpoints: [
        { kind: 'lan' as const, host: '192.168.1.10', port: 22 },
        { kind: 'wan' as const, host: '203.0.113.7', port: 30222 },
      ],
    };
    expect(currentEndpointAddress(server, 'wan')).toEqual({ host: '203.0.113.7', port: 30222 });
    expect(currentEndpointAddress({ host: '10.0.0.1', port: 22 }, 'lan')).toEqual({
      host: '10.0.0.1',
      port: 22,
    });
    expect(
      currentEndpointAddress(
        { host: '10.0.0.1', port: 22, endpoints: [{ kind: 'lan', host: '192.168.1.10', port: 22 }] },
        'wan',
      ),
    ).toBeNull();
  });
});
