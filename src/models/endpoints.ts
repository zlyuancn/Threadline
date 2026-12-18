// 服务器表单里「内网 / 外网」两条入口与契约之间的互转。
//
// 分工：**规则在核心**（只填一条 = 另一边没有入口，不回退）。
// 界面只暴露两条入口；旧的 `host:port` 只在读旧配置时兜底回显到两条入口里。
// 这里只回答"表单字段怎么折成 `endpoints`、怎么回显"，不重复任何判定，
// 否则必然出现"界面看着能存、核心却拒绝"的两套口径。

import type { EndpointKind, ServerEndpoint } from '../api/types';

/** 表单里的两条入口；主机留空表示这一条不设。 */
export interface EndpointDraft {
  lan_host: string;
  lan_port: number;
  wan_host: string;
  wan_port: number;
}

/** 默认端口（两条都给 22：SSH 是常态，用户改一个数字比从 0 开始快）。 */
const DEFAULT_PORT = 22;

export function emptyEndpoints(): EndpointDraft {
  return { lan_host: '', lan_port: DEFAULT_PORT, wan_host: '', wan_port: DEFAULT_PORT };
}

/** 表单 → 契约。主机去空白；留空的那条**不产生条目**。 */
export function buildEndpoints(draft: EndpointDraft): ServerEndpoint[] {
  const out: ServerEndpoint[] = [];
  const lan = draft.lan_host.trim();
  if (lan) {
    out.push({ kind: 'lan', host: lan, port: draft.lan_port });
  }
  const wan = draft.wan_host.trim();
  if (wan) {
    out.push({ kind: 'wan', host: wan, port: draft.wan_port });
  }
  return out;
}

/** 契约 → 表单（编辑时回显）。缺的那条留空，不拿 `host`/`port` 冒充。
 *
 * 旧配置（`endpoints` 为空，只有 `host:port`）把 `host:port` 同时回显到两条入口：
 * 核心对旧配置的口径就是两种位置都走 `host:port`，这样保存后行为不变。 */
export function draftFromEndpoints(
  endpoints?: ServerEndpoint[],
  fallbackHost?: string,
  fallbackPort?: number,
): EndpointDraft {
  if (!endpoints || endpoints.length === 0) {
    if (fallbackHost && fallbackHost.trim()) {
      const port = fallbackPort ?? DEFAULT_PORT;
      return {
        lan_host: fallbackHost,
        lan_port: port,
        wan_host: fallbackHost,
        wan_port: port,
      };
    }
    return emptyEndpoints();
  }
  const lan = endpoints.find((endpoint) => endpoint.kind === 'lan');
  const wan = endpoints.find((endpoint) => endpoint.kind === 'wan');
  return {
    lan_host: lan?.host ?? '',
    lan_port: lan?.port ?? DEFAULT_PORT,
    wan_host: wan?.host ?? '',
    wan_port: wan?.port ?? DEFAULT_PORT,
  };
}

/** 两条入口里第一条有主机的（保存/探测时填核心仍要求的 `host:port` 字段）。 */
export function primaryEndpoint(draft: EndpointDraft): ServerEndpoint | null {
  return buildEndpoints(draft)[0] ?? null;
}

/** 有主机却填了非法端口：就地拦住，别让核心回一句难懂的话。 */
export function hasInvalidPort(endpoints: ServerEndpoint[]): boolean {
  return endpoints.some(
    (endpoint) => !Number.isInteger(endpoint.port) || endpoint.port < 1 || endpoint.port > 65535,
  );
}

/** 当前网络位置真正要连的 `host:port`；旧配置（没有 endpoints）回退到 `host:port`，缺入口返回 null。 */
export function currentEndpointAddress(
  server: { host: string; port: number; endpoints?: ServerEndpoint[] },
  mode: EndpointKind,
): { host: string; port: number } | null {
  const endpoints = server.endpoints ?? [];
  if (endpoints.length === 0) {
    return { host: server.host, port: server.port };
  }
  const current = endpoints.find((endpoint) => endpoint.kind === mode);
  return current ? { host: current.host, port: current.port } : null;
}
