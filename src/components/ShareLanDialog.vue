<script setup lang="ts">
// 第 4 个动作：分享配置到局域网。
//
// 这个窗口开着的时候，本机临时跑一个只认一次性 token 的 HTTP 服务。窗口关掉、
// token 被取走、或五分钟没动静，它就没了——三条收口全在这里：
//
// - **关窗即停**：`watch(open)` 关的时候发 DELETE，端口释放；
// - **一次性**：地址被取走后核心返回 404 且相位切口令态，界面跟着换；
// - **五分钟无操作自动关**：用户操作或状态真正变化（相位/地址/口令变化）才重置计时器，
//   每秒轮询回来的同一状态不重置；口令态同样计时。窗口里显示倒计时与进度条。

import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';

import { mobileApi } from '../api';
import type { ShareStatus } from '../api/types';
import { formatPassphrase } from '../models/migration';
import QrCode from './QrCode.vue';

const open = defineModel<boolean>({ required: true });

/** 五分钟没有任何操作就自动关闭——不会留下一个没人看管的监听器。 */
const IDLE_MS = 5 * 60 * 1000;
const POLL_MS = 1000;

const includeCredentials = ref(true);
const status = ref<ShareStatus | null>(null);
const starting = ref(false);
const error = ref('');

let pollTimer: number | null = null;
let idleTimer: number | null = null;
let tickTimer: number | null = null;

/** 自动关闭的截止时间戳（毫秒）；未分享时为 0。 */
const idleDeadline = ref(0);
const nowTick = ref(Date.now());

const active = computed(() => Boolean(status.value?.active));
const phase = computed(() => status.value?.phase ?? 'idle');
const remainingMs = computed(() => Math.max(0, idleDeadline.value - nowTick.value));
const remainingText = computed(() => {
  const total = Math.ceil(remainingMs.value / 1000);
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
});
const remainingPct = computed(() =>
  idleDeadline.value === 0
    ? 0
    : Math.min(100, Math.max(0, (remainingMs.value / IDLE_MS) * 100)),
);
const grouped = computed(() =>
  status.value?.passphrase ? formatPassphrase(status.value.passphrase) : '',
);
const counts = computed(() => {
  const value = status.value;
  if (!value) {
    return '';
  }
  const credentials = value.credentials > 0 ? ` / ${value.credentials} 条凭据` : '';
  return `${value.servers} 台服务器 / ${value.forwards} 条服务${credentials}`;
});

function clearPoll(): void {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer);
    pollTimer = null;
  }
}

function clearIdle(): void {
  if (idleTimer !== null) {
    window.clearTimeout(idleTimer);
    idleTimer = null;
  }
}

function clearTick(): void {
  if (tickTimer !== null) {
    window.clearInterval(tickTimer);
    tickTimer = null;
  }
}

function startTick(): void {
  if (tickTimer !== null) {
    return;
  }
  nowTick.value = Date.now();
  tickTimer = window.setInterval(() => {
    nowTick.value = Date.now();
  }, 500);
}

/** 用户操作或状态真正变化时续上五分钟；轮询返回同一状态不调用它。 */
function touch(): void {
  if (!open.value || !active.value) {
    return;
  }
  const deadline = Date.now() + IDLE_MS;
  idleDeadline.value = deadline;
  nowTick.value = Date.now();
  startTick();
  clearIdle();
  idleTimer = window.setTimeout(() => {
    ElMessage.info('分享窗口五分钟没有操作，已自动关闭');
    open.value = false;
  }, IDLE_MS);
}

function apply(next: ShareStatus): void {
  const prev = status.value;
  const changed =
    !prev ||
    prev.active !== next.active ||
    prev.phase !== next.phase ||
    prev.address !== next.address ||
    prev.passphrase !== next.passphrase;
  status.value = next;
  if (!next.active) {
    clearPoll();
    clearIdle();
    clearTick();
    idleDeadline.value = 0;
    return;
  }
  if (next.phase === 'passphrase') {
    // 口令态不再轮询：地址已经失效，再问也不会有新情况；重新生成会重新开启轮询。
    // 但自动关闭计时照常走（对方迟迟不扫口令时也不能留一个没人看管的监听）。
    clearPoll();
  } else if (pollTimer === null) {
    pollTimer = window.setInterval(() => {
      void refresh();
    }, POLL_MS);
  }
  if (changed) {
    touch();
  } else {
    startTick();
  }
}

async function refresh(): Promise<void> {
  try {
    apply(await mobileApi.shareStatus());
  } catch {
    // 轮询失败不打扰界面：下一次还会问；真的关掉了，用户点「完成」也能收场。
  }
}

async function start(): Promise<void> {
  error.value = '';
  starting.value = true;
  try {
    apply(await mobileApi.shareStart(includeCredentials.value));
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e);
  } finally {
    starting.value = false;
  }
}

/** 重新生成：核心会先收掉旧会话，旧地址立刻 404。 */
function regenerate(): void {
  void start();
}

async function shutdown(): Promise<void> {
  clearPoll();
  clearIdle();
  clearTick();
  idleDeadline.value = 0;
  status.value = null;
  try {
    await mobileApi.shareStop();
  } catch {
    // 关闭失败也不该把窗口卡住：核心侧下次 start 会先收掉旧会话。
  }
}

async function copy(text: string, label: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success(`${label}已复制`);
  } catch {
    ElMessage.error('复制失败，请手动选中');
  }
}

watch(open, (value) => {
  if (value) {
    includeCredentials.value = true;
    status.value = null;
    error.value = '';
    // 正常路径下没有残留会话；但上一次异常关闭可能留下一个，先问一句再决定显示什么。
    void refresh();
  } else {
    void shutdown();
  }
});

onBeforeUnmount(() => {
  void shutdown();
});
</script>

<template>
  <el-dialog
    v-model="open"
    title="分享配置到局域网"
    width="620px"
    :close-on-click-modal="false"
  >
    <!-- 点在这块区域里的任何地方都算「还在看这个窗口」，自动关闭的计时器跟着续。 -->
    <div @pointerdown="touch" @keydown="touch">
    <template v-if="!active">
      <p class="hint" style="margin-top: 0">
        在这台电脑上临时开一个只对同一局域网开放的入口。对方扫码或打开地址取走配置包，
        口令要在包被取走之后才会出现在这里。
      </p>

      <div class="service-row" style="margin: 14px 0">
        <el-checkbox v-model="includeCredentials">包含登录凭据</el-checkbox>
      </div>
      <p class="hint">
        不勾选时对方会把服务器标成「待填」。无论勾不勾选，传过去的都是加密包。
      </p>

      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <template v-else-if="phase === 'address'">
      <p class="hint" style="margin-top: 0">
        对方手机扫码，或在电脑上打开这个地址（也可以粘进本机的「从局域网地址导入」）。取走一次后地址立刻失效。
      </p>
      <div class="share-body">
        <QrCode :value="status?.address ?? ''" :size="188" label="分享地址二维码" />
        <div class="share-side">
          <span class="hint" style="margin: 0">局域网地址</span>
          <code class="mono addr">{{ status?.address }}</code>
          <p class="hint">包含 {{ counts }}。</p>
          <p class="hint">
            包被取走之后，这里会换成<strong>口令</strong>——口令现在不在屏幕上。
          </p>
          <div class="share-actions">
            <button class="btn" @click="copy(status?.address ?? '', '地址')">复制地址</button>
            <button class="btn" :disabled="starting" @click="regenerate">重新生成</button>
          </div>
        </div>
      </div>
    </template>

    <template v-else>
      <p class="hint" style="margin-top: 0">
        地址已被取走。现在把 32 位口令交给对方：手机扫码，电脑复制下面这串。
      </p>
      <div class="share-body">
        <QrCode :value="status?.passphrase ?? ''" :size="188" label="口令二维码" />
        <div class="share-side">
          <span class="hint" style="margin: 0">口令</span>
          <code class="pass-text">{{ grouped }}</code>
          <p class="hint">
            如果刚才访问地址的<strong>不是你本人</strong>，点「重新生成」——旧地址与旧口令会一起作废。
          </p>
          <div class="share-actions">
            <button class="btn" @click="copy(status?.passphrase ?? '', '口令')">复制口令</button>
            <button class="btn" :disabled="starting" @click="regenerate">重新生成</button>
          </div>
        </div>
      </div>
      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <p class="hint idle-note">
      <template v-if="active">
        窗口将在 <strong class="idle-count">{{ remainingText }}</strong> 后自动关闭；关闭即停止局域网监听。
      </template>
      <template v-else>窗口会在五分钟无操作后自动关闭；关闭即停止局域网监听。</template>
    </p>
    <div
      v-if="active"
      class="idle-meter"
      role="progressbar"
      aria-label="自动关闭倒计时"
      :aria-valuemin="0"
      :aria-valuemax="100"
      :aria-valuenow="Math.round(remainingPct)"
    >
      <div class="idle-meter-fill" :style="{ width: remainingPct + '%' }"></div>
    </div>
    </div>

    <template #footer>
      <template v-if="!active">
        <button class="btn" @click="open = false">取消</button>
        <button class="btn is-primary" :disabled="starting" @click="start">
          {{ starting ? '启动中…' : '开始分享' }}
        </button>
      </template>
      <template v-else>
        <button class="btn is-primary" @click="open = false">完成</button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.share-body {
  display: flex;
  gap: 18px;
  align-items: flex-start;
  margin: 12px 0;
}

.share-side {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  flex: 1;
}

.addr {
  font-size: 12px;
  word-break: break-all;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--surface-2, rgba(127, 127, 127, 0.12));
}

.pass-text {
  font-family: var(--mono, monospace);
  font-size: 13px;
  letter-spacing: 1px;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--surface-2, rgba(127, 127, 127, 0.12));
  word-break: break-all;
}

.share-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.idle-note {
  margin: 4px 0 0;
  font-size: 11px;
}

.idle-count {
  font-variant-numeric: tabular-nums;
  color: var(--el-color-primary, #2563eb);
}

.idle-meter {
  height: 4px;
  margin-top: 8px;
  border-radius: 999px;
  background: var(--surface-2, rgba(127, 127, 127, 0.16));
  overflow: hidden;
}

.idle-meter-fill {
  height: 100%;
  border-radius: 999px;
  background: var(--el-color-primary, #2563eb);
  transition: width 0.5s linear;
}

.form-error {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--el-color-danger);
}
</style>
