import { describe, expect, it } from 'vitest';

import { qrMatrix, qrSvg } from './qr';
import { SHARE_ADDRESS, SHARE_ADDRESS_MATRIX } from './qr.fixtures';

describe('qrMatrix', () => {
  /**
   * 参照矩阵锁住 vendored 生成器：这不是「重写一遍算法再自己验证自己」，
   * 而是拿上游 1.4.4 的真实输出当基准。生成器被改坏（或谁换了一份实现）时立刻红。
   */
  it('matches the reference matrix for a share address', () => {
    const { size, rows } = qrMatrix(SHARE_ADDRESS);
    expect(size).toBe(33);
    expect(rows).toEqual(SHARE_ADDRESS_MATRIX);
  });

  /** 三个定位图形：左上/右上/左下各 7×7 的「回」字，缺一个就扫不出来。 */
  it('draws the three finder patterns', () => {
    const { rows } = qrMatrix(SHARE_ADDRESS);
    const expectFinder = (top: number, left: number, label: string) => {
      const block = rows
        .slice(top, top + 7)
        .map((row) => row.slice(left, left + 7));
      expect(block[0], `${label} 第一行必须是实心`).toBe('1111111');
      expect(block[1], `${label} 第二行必须是空一圈`).toBe('1000001');
      expect(block[3], `${label} 中心 3×3 必须实心`).toBe('1011101');
      expect(block[6], `${label} 最后一行必须是实心`).toBe('1111111');
    };
    expectFinder(0, 0, '左上');
    expectFinder(0, 26, '右上');
    expectFinder(26, 0, '左下');
  });

  it('keeps the same input stable and rejects empty text', () => {
    expect(qrMatrix(SHARE_ADDRESS).rows).toEqual(qrMatrix(SHARE_ADDRESS).rows);
    expect(() => qrMatrix('   ')).toThrow('二维码内容不能为空');
  });

  /** 32 位口令比地址短，版本必然更小：口令码在小窗里也要能扫。 */
  it('uses a smaller version for a passphrase than for an address', () => {
    const passphrase = 'A7K3QM2X9PBD4H6R8T2VW5YZ3C7N4M6Q';
    const code = qrMatrix(passphrase);
    expect(code.size).toBeLessThan(33);
    expect((code.size - 21) % 4).toBe(0);
    expect(code.rows).toHaveLength(code.size);
    expect(code.rows.every((row) => row.length === code.size)).toBe(true);
  });
});

describe('qrSvg', () => {
  it('produces a scalable svg with a quiet zone', () => {
    const svg = qrSvg(SHARE_ADDRESS, { cellSize: 4 });
    expect(svg.startsWith('<svg')).toBe(true);
    // 33 模块 + 两侧各 4 模块静区 = 41 模块 → 41 × 4 像素
    expect(svg).toContain('viewBox="0 0 164 164"');
    expect(svg).toContain('fill="white"');
  });

  it('rejects empty input instead of drawing an empty code', () => {
    expect(() => qrSvg('')).toThrow();
  });
});
