// 「配置迁移」的纯件：口令的展示与校验、base64 → 字节。
//
// 归属：纯件（models）。**不含判定规则**——口令对不对由核心用 GCM 认证回答；
// 这里只回答「用户粘进来的这一串，够不够 32 个字符」这种界面级问题。
//
// 口径与核心 `foundation::bundle::normalize_passphrase` 保持一致：
// 去空白与连字符、转大写、只留 ASCII 字母数字。两端口径不同就会出现
// 「界面说 32 位、核心说不对」——那是最难排查的一类不一致。

/** 与核心 `PASSPHRASE_LEN` 一致。 */
export const PASSPHRASE_LEN = 32;

/** 规范化：`a7k3-qm2x 9pbd` → `A7K3QM2X9PBD`。 */
export function normalizePassphrase(input: string): string {
  return input
    .replace(/[^0-9a-z]/gi, '')
    .toUpperCase()
    .slice(0, PASSPHRASE_LEN);
}

/** 每 4 个字符一组的展示形态（可读、可核对）；不改变实际口令。 */
export function formatPassphrase(input: string): string {
  const normalized = normalizePassphrase(input);
  return normalized.match(/.{1,4}/g)?.join('-') ?? '';
}

/** 够不够 32 位。**不判断对错**——对错只有核心的 GCM 认证能回答。 */
export function passphraseReady(input: string): boolean {
  return normalizePassphrase(input).length === PASSPHRASE_LEN;
}

/** 剩下还差几位（界面用来写「还差 12 位」）。 */
export function passphraseMissing(input: string): number {
  return Math.max(0, PASSPHRASE_LEN - normalizePassphrase(input).length);
}

/** base64 → 字节。导出时核心给的是 base64，保存对话框要字节。 */
export function base64ToBytes(text: string): Uint8Array {
  const binary = atob(text);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.charCodeAt(index);
  }
  return bytes;
}

/**
 * 字节 → base64。导入时文件对话框给的是字节，核心要 base64。
 *
 * 分块转换：`String.fromCharCode(...全部字节)` 在几十 KB 以上会撑爆调用栈。
 */
export function bytesToBase64(bytes: Uint8Array): string {
  let binary = '';
  const step = 0x8000;
  for (let index = 0; index < bytes.length; index += step) {
    binary += String.fromCharCode(...bytes.subarray(index, index + step));
  }
  return btoa(binary);
}

/** 人读的大小：`1.2 KB`。导入前让用户核对「选的是不是那个文件」。 */
export function formatBytes(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** 局域网地址的**展示**裁剪：太长时中段省略，但复制出去的仍是完整地址。 */
export function shortAddress(address: string, max = 48): string {
  if (address.length <= max) {
    return address;
  }
  const head = address.slice(0, Math.ceil((max - 1) / 2));
  const tail = address.slice(-Math.floor((max - 1) / 2));
  return `${head}…${tail}`;
}
