// 二维码：把「局域网地址」或「32 位口令」画成可扫的图。
//
// 归属：纯件（models）。只有一个职责：内容 → 矩阵 / SVG。**不含任何迁移语义**。
//
// 生成器来自 vendored 的 `qrcode-generator`（见 `src/vendor/qrcode.ts` 头注释）。
// 用 M 级纠错：手机扫屏幕时总有反光与摩尔纹，L 级容错偏低；H 级会把 62 字节的地址
// 顶到版本 8 以上（格子数翻倍），反而更难扫。M 级下地址是 v5（33×33），口令是 v3。

import qrcode from '../vendor/qrcode';

export type QrLevel = 'L' | 'M' | 'Q' | 'H';

export interface QrMatrix {
  /** 边长（模块数，不含静区）。 */
  size: number;
  /** 每行一个字符串，`'1'` = 黑块。 */
  rows: string[];
}

interface QrCode {
  addData(data: string): void;
  make(): void;
  getModuleCount(): number;
  isDark(row: number, col: number): boolean;
  createSvgTag(options: { cellSize?: number; margin?: number; scalable?: boolean }): string;
}

type QrFactory = (typeNumber: number, level: QrLevel) => QrCode;

// vendored 文件没有类型声明（`@ts-nocheck`），这里只暴露用到的那几个方法。
const factory = qrcode as unknown as QrFactory;

function build(text: string, level: QrLevel): QrCode {
  const value = text.trim();
  if (!value) {
    throw new Error('二维码内容不能为空');
  }
  // `0` = 版本自动：内容长度决定 1–40，地址与口令都远不到上限。
  const code = factory(0, level);
  code.addData(value);
  code.make();
  return code;
}

/** 生成矩阵（测试与自定义渲染用）。 */
export function qrMatrix(text: string, level: QrLevel = 'M'): QrMatrix {
  const code = build(text, level);
  const size = code.getModuleCount();
  const rows: string[] = [];
  for (let row = 0; row < size; row += 1) {
    let line = '';
    for (let col = 0; col < size; col += 1) {
      line += code.isDark(row, col) ? '1' : '0';
    }
    rows.push(line);
  }
  return { size, rows };
}

/**
 * 生成 SVG（可直接 `v-html`）。
 *
 * `margin` 的单位**不是模块数，是像素**（生成器的口径）：默认给 `cellSize * 4`，
 * 也就是规范要求的 4 模块静区——静区不足时有些扫码器会贴着边缘失败。
 * `scalable` 让 SVG 带 viewBox 并铺满容器，屏幕上放大缩小时不会糊。
 */
export function qrSvg(
  text: string,
  options: { cellSize?: number; margin?: number; level?: QrLevel } = {},
): string {
  const { cellSize = 4, level = 'M' } = options;
  const margin = options.margin ?? cellSize * 4;
  return build(text, level).createSvgTag({ cellSize, margin, scalable: true });
}
