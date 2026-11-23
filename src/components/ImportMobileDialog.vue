<script setup lang="ts">
// 第 1、2 个动作：从文件 / 从局域网地址导入。
//
// 两条通道共用一套「取包 → 输口令 → 解密预览 → 确认落盘」：
// 差别只在包怎么来（系统文件对话框 / 核心代取局域网地址）。所以只有一个组件。
//
// 电脑端**不扫码、不支持相册识别**：没有摄像头，口令只能粘贴或手输。
// 不引入第二条解析路径，也就不会出现「扫出来的和粘进来的行为不一致」。

import { computed, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';

import { mobileApi } from '../api';
import { isTauri, openProfilePackage } from '../api/native';
import type { BundleApplyResult, BundlePreview, MobileFetchResult } from '../api/types';
import {
  bytesToBase64,
  formatBytes,
  normalizePassphrase,
  passphraseMissing,
  passphraseReady,
} from '../models/migration';
import ImportPreviewDialog from './ImportPreviewDialog.vue';

const props = defineProps<{
  /** 打开时默认停在哪个来源（对应设置页里点的是哪个按钮）。 */
  mode: 'file' | 'lan';
}>();

const open = defineModel<boolean>({ required: true });

const step = ref<'source' | 'preview'>('source');
const source = ref<'file' | 'lan'>('file');

/** 取到的包：base64 + 一句人读的来源说明。两处来源都落到这两个字段。 */
const bundleBase64 = ref('');
const bundleLabel = ref('');

const picking = ref(false);
const fetching = ref(false);
const previewing = ref(false);
const applying = ref(false);

const address = ref('');
const passphrase = ref('');
const preview = ref<BundlePreview | null>(null);
const error = ref('');
const notice = ref('');

const typed = computed(() => normalizePassphrase(passphrase.value).length);
const ready = computed(() => passphraseReady(passphrase.value));
const missing = computed(() => passphraseMissing(passphrase.value));

function reset(): void {
  step.value = 'source';
  source.value = props.mode;
  bundleBase64.value = '';
  bundleLabel.value = '';
  address.value = '';
  passphrase.value = '';
  preview.value = null;
  error.value = '';
  notice.value = '';
  picking.value = false;
  fetching.value = false;
  previewing.value = false;
  applying.value = false;
}

watch(open, (value) => {
  if (value) {
    reset();
  }
});

function message(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

async function pickFile(): Promise<void> {
  error.value = '';
  notice.value = '';
  picking.value = true;
  try {
    const file = await openProfilePackage('tlmobile');
    if (!file) {
      return; // 取消选择：什么都不做，也不报错
    }
    // 先认格式再要口令：选错了文件却要人等输完 32 位才说「打不开」，是最没必要的消耗。
    // 旧桌面包 `.threadline` 是明文 zip（PK），新包是 TLMB；两种都说清楚。
    const magic = String.fromCharCode(...file.bytes.subarray(0, 4));
    if (magic === 'PK\u0003\u0004') {
      error.value =
        '这是旧版 .threadline 桌面配置包（明文 zip）。新版改用加密的 .tlmobile，' +
        '请在对方电脑用新版本重新导出。';
      return;
    }
    if (magic !== 'TLMB') {
      error.value = '这不是 Threadline 配置文件（.tlmobile）。';
      return;
    }
    bundleBase64.value = bytesToBase64(file.bytes);
    bundleLabel.value = `${file.name}（${formatBytes(file.bytes.length)}）`;
    notice.value = '已取到文件，接下来输入口令。';
  } catch (e) {
    error.value = message(e);
  } finally {
    picking.value = false;
  }
}

async function fetchFromLan(): Promise<void> {
  error.value = '';
  notice.value = '';
  if (!address.value.trim()) {
    error.value = '先粘贴对方给的局域网地址';
    return;
  }
  fetching.value = true;
  try {
    const fetched: MobileFetchResult = await mobileApi.fetch(address.value.trim());
    bundleBase64.value = fetched.data_base64;
    bundleLabel.value = `局域网地址（${formatBytes(fetched.bytes)}）`;
    notice.value = '已取到配置包。对方窗口上的地址已经换成了口令，去对方那里看一下。';
  } catch (e) {
    // 地址格式、私网判断、超时、404 都由核心回答；这里原样显示，不改写。
    error.value = message(e);
  } finally {
    fetching.value = false;
  }
}

async function doPreview(): Promise<void> {
  error.value = '';
  if (!bundleBase64.value) {
    error.value = source.value === 'file' ? '先选择一个 .tlmobile 文件' : '先取到配置包';
    return;
  }
  if (!ready.value) {
    error.value = `口令是 32 位，还差 ${missing.value} 位`;
    return;
  }
  previewing.value = true;
  try {
    preview.value = await mobileApi.preview({
      data_base64: bundleBase64.value,
      passphrase: normalizePassphrase(passphrase.value),
    });
    step.value = 'preview';
  } catch (e) {
    // 「口令不对，或文件已损坏」是同一个结论（GCM 认证只有一个答案），原样显示。
    error.value = message(e);
  } finally {
    previewing.value = false;
  }
}

async function doApply(): Promise<void> {
  error.value = '';
  applying.value = true;
  try {
    const result: BundleApplyResult = await mobileApi.apply({
      data_base64: bundleBase64.value,
      passphrase: normalizePassphrase(passphrase.value),
    });
    ElMessage.success(summary(result));
    open.value = false;
  } catch (e) {
    error.value = message(e);
    step.value = 'source';
  } finally {
    applying.value = false;
  }
}

function summary(result: BundleApplyResult): string {
  const parts = [`新增 ${result.added} 台`, `覆盖 ${result.replaced} 台`, `保留 ${result.kept} 台`];
  if (result.credentials > 0) {
    parts.push(`凭据 ${result.credentials} 条`);
  }
  return `已导入：${parts.join(' / ')}`;
}
</script>

<template>
  <el-dialog
    v-model="open"
    :title="step === 'preview' ? '确认导入' : source === 'file' ? '从文件导入配置' : '从局域网地址导入'"
    width="600px"
    :close-on-click-modal="false"
  >
    <template v-if="step === 'source'">
      <div class="tabs">
        <button class="tab" :class="{ 'is-active': source === 'file' }" @click="source = 'file'">
          从文件
        </button>
        <button class="tab" :class="{ 'is-active': source === 'lan' }" @click="source = 'lan'">
          从局域网地址
        </button>
      </div>

      <template v-if="source === 'file'">
        <p class="hint" style="margin-top: 0">
          选一个对方导出的 <span class="mono">.tlmobile</span> 文件。文件用 32 位口令加密，
          口令在对方的导出窗口上（文本或二维码）。
        </p>
        <div class="row">
          <button class="btn" :disabled="picking" @click="pickFile">
            {{ picking ? '读取中…' : '选择 .tlmobile 文件…' }}
          </button>
        </div>
        <p v-if="!isTauri()" class="hint">
          浏览器预览里没有系统文件对话框，请在桌面程序里使用这一项。
        </p>
      </template>

      <template v-else>
        <p class="hint" style="margin-top: 0">
          粘贴对方在「分享配置到局域网」里复制的地址（形如
          <span class="mono">http://192.168.x.x:端口/s/…</span>）。
          只支持同一局域网内的地址。
        </p>
        <div class="row">
          <input
            v-model="address"
            class="input"
            placeholder="http://192.168.x.x:端口/s/…"
            @keyup.enter="fetchFromLan"
          />
          <button class="btn" :disabled="fetching" @click="fetchFromLan">
            {{ fetching ? '获取中…' : '获取' }}
          </button>
        </div>
      </template>

      <p v-if="bundleLabel" class="picked">
        已取到：<span class="mono">{{ bundleLabel }}</span>
      </p>
      <p v-if="notice" class="hint">{{ notice }}</p>

      <div class="row pass-row">
        <label class="label">口令</label>
        <el-input
          v-model="passphrase"
          type="password"
          show-password
          placeholder="32 位，粘贴即可（带不带连字符都行）"
          @keyup.enter="doPreview"
        />
        <span class="counter" :class="{ 'is-ready': ready }">{{ typed }}/32</span>
      </div>

      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <template v-else>
      <ImportPreviewDialog
        v-if="preview"
        :preview="preview"
        :busy="applying"
        @cancel="step = 'source'"
        @confirm="doApply"
      />
      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <template v-if="step === 'source'" #footer>
      <button class="btn" @click="open = false">取消</button>
      <button class="btn is-primary" :disabled="previewing || !bundleBase64" @click="doPreview">
        {{ previewing ? '解密中…' : '导入' }}
      </button>
    </template>
  </el-dialog>
</template>

<style scoped>
.tabs {
  display: flex;
  gap: 6px;
  margin-bottom: 12px;
}

.tab {
  padding: 5px 12px;
  font-size: 12px;
  border-radius: 14px;
  border: 1px solid var(--border-1, rgba(127, 127, 127, 0.35));
  background: transparent;
  color: var(--text-2);
  cursor: pointer;
}

.tab.is-active {
  color: var(--text-1);
  border-color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-color-primary) 12%, transparent);
}

.row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 10px 0;
}

.input {
  flex: 1;
  min-width: 0;
  padding: 6px 10px;
  font-size: 12px;
  border-radius: 6px;
  border: 1px solid var(--border-1, rgba(127, 127, 127, 0.35));
  background: var(--surface-2, rgba(127, 127, 127, 0.08));
  color: var(--text-1);
}

.input:focus {
  outline: none;
  border-color: var(--el-color-primary);
}

.picked {
  margin: 8px 0;
  font-size: 12px;
  color: var(--text-1);
  word-break: break-all;
}

.pass-row {
  margin-top: 14px;
}

.label {
  flex: none;
  font-size: 12px;
  color: var(--text-2);
}

.counter {
  flex: none;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: var(--text-2);
}

.counter.is-ready {
  color: var(--el-color-success);
}

.form-error {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--el-color-danger);
}
</style>
