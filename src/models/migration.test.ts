import { describe, expect, it } from 'vitest';

import {
  PASSPHRASE_LEN,
  base64ToBytes,
  formatBytes,
  formatPassphrase,
  normalizePassphrase,
  passphraseMissing,
  passphraseReady,
  shortAddress,
} from './migration';

const PASS = 'A7K3QM2X9PBD4H6R8T2VW5YZ3C7N4M6Q';

describe('passphrase', () => {
  /** 用户会从二维码、微信、密码管理器里粘过来，形态完全不可控。 */
  it('normalizes dashes, spaces and lowercase', () => {
    expect(normalizePassphrase('a7k3-qm2x 9pbd\t4h6r')).toBe('A7K3QM2X9PBD4H6R');
    expect(normalizePassphrase(PASS)).toBe(PASS);
  });

  it('formats into groups of four without changing the value', () => {
    expect(formatPassphrase(PASS)).toBe('A7K3-QM2X-9PBD-4H6R-8T2V-W5YZ-3C7N-4M6Q');
    expect(normalizePassphrase(formatPassphrase(PASS))).toBe(PASS);
    expect(formatPassphrase('abc')).toBe('ABC');
  });

  /** 只判长度，不判对错：对错由核心的 GCM 认证回答。 */
  it('counts readiness purely by length', () => {
    expect(passphraseReady(PASS)).toBe(true);
    expect(passphraseReady(formatPassphrase(PASS))).toBe(true);
    expect(passphraseReady(PASS.slice(0, 31))).toBe(false);
    expect(passphraseMissing(PASS.slice(0, 20))).toBe(12);
    expect(passphraseMissing(PASS)).toBe(0);
    expect(passphraseMissing(`${PASS}EXTRA`)).toBe(0);
  });

  it('does not let extra characters leak past the fixed length', () => {
    expect(normalizePassphrase(`${PASS}ZZZZ`)).toHaveLength(PASSPHRASE_LEN);
  });
});

describe('base64ToBytes', () => {
  it('round-trips through btoa', () => {
    const text = 'TLMB-hello';
    const encoded = btoa(text);
    expect(new TextDecoder().decode(base64ToBytes(encoded))).toBe(text);
  });

  it('handles all byte values', () => {
    const raw = new Uint8Array([0, 1, 127, 128, 254, 255]);
    const encoded = btoa(String.fromCharCode(...raw));
    expect(Array.from(base64ToBytes(encoded))).toEqual(Array.from(raw));
  });
});

describe('display helpers', () => {
  it('formats sizes for humans', () => {
    expect(formatBytes(12)).toBe('12 B');
    expect(formatBytes(2048)).toBe('2.0 KB');
    expect(formatBytes(3 * 1024 * 1024)).toBe('3.0 MB');
  });

  /** 中段省略只影响展示：复制按钮用的仍是完整地址。 */
  it('truncates long addresses from the middle', () => {
    const address = 'http://192.168.28.213:47123/s/9f3c1e7a5b2d48c6a1e0f7b3c9d2458e';
    const short = shortAddress(address, 32);
    expect(short).toContain('…');
    expect(short.length).toBeLessThanOrEqual(32);
    expect(short.startsWith('http://')).toBe(true);
    expect(shortAddress('http://a.b', 32)).toBe('http://a.b');
  });
});
