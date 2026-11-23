// 「配置迁移」的端点封装：四个动作全部落在 `/mobile` 前缀下。
//
// 一句话分工：**核心出包/解包，前端只搬字节**。
// 口令由核心生成、凭据明文只在核心内；这里没有任何"加密/解密"的实现，
// 也没有第二套"这个地址能不能用"的判定——那两件事都只有一份，在核心。

import { http } from './client';
import type {
  BundleApplyResult,
  BundlePreview,
  MobileBundleRequest,
  MobileExportResult,
  MobileFetchResult,
  ShareStatus,
} from './types';

export const mobileApi = {
  /**
   * 出包（导出到文件 / 分享到局域网共用）。
   *
   * 走 `postSlow`：Argon2id 派生密钥在桌面约 0.2 s，加上 gzip 与 GCM，
   * 冷启动时可能超过默认超时；这个接口不该被 15 秒掐断。
   */
  export: (includeCredentials: boolean) =>
    http.postSlow<MobileExportResult>('/mobile/export', {
      server_ids: [],
      include_credentials: includeCredentials,
    }),

  /** 核心代取局域网包（WebView 直接 fetch 会被 CORS 拦，见核心注释）。 */
  fetch: (address: string) =>
    http.postSlow<MobileFetchResult>('/mobile/fetch', { address }),

  /** 解密 + 差异预览。**不落盘**。 */
  preview: (req: MobileBundleRequest) =>
    http.postSlow<BundlePreview>('/mobile/preview', req),

  /** 解密 + 按作用域替换落盘。口令错会在这里同样被挡住（重解一遍，不缓存明文）。 */
  apply: (req: MobileBundleRequest) =>
    http.postSlow<BundleApplyResult>('/mobile/apply', req),

  /** 当前分享状态：1 秒轮询一次。地址被取走 → `phase` 变 `passphrase`。 */
  shareStatus: () => http.get<ShareStatus>('/mobile/share'),

  /** 开始或重新生成：同一个动作，旧地址立刻失效。 */
  shareStart: (includeCredentials: boolean) =>
    http.post<ShareStatus>('/mobile/share', { include_credentials: includeCredentials }),

  /** 关窗即停：端口随监听器释放。 */
  shareStop: () => http.del<void>('/mobile/share'),
};
