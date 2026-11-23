<script setup lang="ts">
// 第 3 个动作：导出配置到文件（`.tlmobile`）。
//
// 两条硬规则，界面上要能看出来：
//
// 1. **口令在文件保存成功之前根本不显示**——文件没落地，口令没有意义；
// 2. **保存成功后也不自动展开**：屏幕上只有一个「显示口令」按钮，
//    避免口令自己躺在那里被路过的人看到。关窗时如果一直没看，要拦一次，
//    否则会安静地产生一个永远打不开的文件。

import { computed, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import { mobileApi } from '../api';
import { isTauri, saveProfilePackage } from '../api/native';
import type { MobileExportResult } from '../api/types';
import { base64ToBytes, formatPassphrase } from '../models/migration';
import QrCode from './QrCode.vue';

const open = defineModel<boolean>({ required: true });

const includeCredentials = ref(true);
const exporting = ref(false);
const error = ref('');
const result = ref<MobileExportResult | null>(null);
/** 实际落点（Tauri）；浏览器下载时为 `null`。 */
const savedPath = ref<string | null>(null);
const revealed = ref(false);

const grouped = computed(() => (result.value ? formatPassphrase(result.value.passphrase) : ''));
const counts = computed(() => {
  const value = result.value;
  if (!value) {
    return '';
  }
  const credentials = value.credentials > 0 ? ` / ${value.credentials} 条凭据` : '';
  return `${value.servers} 台服务器 / ${value.forwards} 条服务${credentials}`;
});

function reset(): void {
  includeCredentials.value = true;
  exporting.value = false;
  error.value = '';
  result.value = null;
  savedPath.value = null;
  revealed.value = false;
}

watch(open, (value) => {
  if (value) {
    reset();
  }
});

async function doExport(): Promise<void> {
  exporting.value = true;
  error.value = '';
  try {
    const exported = await mobileApi.export(includeCredentials.value);
    const bytes = base64ToBytes(exported.data_base64);
    if (isTauri()) {
      const path = await saveProfilePackage(bytes, exported.file_name, 'tlmobile');
      if (!path) {
        // 用户在保存对话框里点了取消：不进入结果阶段，也不显示口令。
        return;
      }
      savedPath.value = path;
    } else {
      // 浏览器调试：没有系统保存框，退回普通下载。
      const blob = new Blob([bytes as BlobPart], { type: 'application/octet-stream' });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = exported.file_name;
      link.click();
      URL.revokeObjectURL(url);
    }
    result.value = exported;
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e);
  } finally {
    exporting.value = false;
  }
}

async function copyPassphrase(): Promise<void> {
  if (!result.value) {
    return;
  }
  try {
    await navigator.clipboard.writeText(result.value.passphrase);
    ElMessage.success('口令已复制');
  } catch {
    ElMessage.error('复制失败，请手动选中口令');
  }
}

/**
 * 关窗前的最后一道闸：出过包、但用户从没点开过口令。
 *
 * 「仍然关闭」是允许的——那是用户的明确选择；但绝不能一声不响地关掉。
 */
async function confirmClose(): Promise<boolean> {
  if (!result.value || revealed.value) {
    return true;
  }
  try {
    await ElMessageBox.confirm(
      '这个文件已用口令加密，你还没查看口令。关闭后文件将无法打开（只能重新导出）。',
      '口令还没看',
      {
        confirmButtonText: '查看口令',
        cancelButtonText: '仍然关闭',
        type: 'warning',
        distinguishCancelAndClose: true,
      },
    );
    // 选「查看口令」：不关窗，就地展开。
    revealed.value = true;
    return false;
  } catch {
    // 选「仍然关闭」（cancel）或点 ×（close）：都按关闭处理。
    return true;
  }
}

function requestClose(): void {
  void confirmClose().then((allowed) => {
    if (allowed) {
      open.value = false;
    }
  });
}

function beforeClose(done: () => void): void {
  void confirmClose().then((allowed) => {
    if (allowed) {
      done();
    }
  });
}
</script>

<template>
  <el-dialog
    v-model="open"
    title="导出配置到文件"
    width="560px"
    :before-close="beforeClose"
    :close-on-click-modal="false"
  >
    <template v-if="!result">
      <p class="hint" style="margin-top: 0">
        导出一个加密的配置文件（<span class="mono">.tlmobile</span>）。
        发给另一台设备（手机或电脑）后，在对方的「从文件导入」里选它，再输入下面这串口令——手机可扫码。
      </p>

      <div class="service-row" style="margin: 14px 0">
        <el-checkbox v-model="includeCredentials">包含登录凭据</el-checkbox>
      </div>
      <p class="hint">
        勾选后对方导入完成即可直接连接；不勾选时对方会把服务器标成「待填」，
        需要自己补一次密码。<strong>无论勾不勾选，文件都加密</strong>：它仍然包含地址、
        用户名、主机指纹与服务结构。没有「明文导出」这个选项。
      </p>

      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <template v-else>
      <p class="hint" style="margin-top: 0">文件已保存。</p>
      <p class="mono saved-path">{{ savedPath ?? '已下载到浏览器的默认下载目录' }}</p>
      <p class="hint">包含 {{ counts }}。</p>

      <div class="pass-block">
        <button v-if="!revealed" class="btn" @click="revealed = true">显示口令</button>

        <div v-else class="pass-revealed">
          <QrCode :value="result.passphrase" :size="176" label="口令二维码" />
          <div class="pass-side">
            <span class="hint" style="margin: 0">手机扫码拿口令；电脑直接复制下面这串</span>
            <code class="pass-text">{{ grouped }}</code>
            <div class="pass-actions">
              <button class="btn" @click="copyPassphrase">复制口令</button>
              <button class="btn" @click="revealed = false">隐藏</button>
            </div>
          </div>
        </div>
      </div>

      <p v-if="error" class="form-error">{{ error }}</p>
    </template>

    <template #footer>
      <template v-if="!result">
        <button class="btn" @click="requestClose">取消</button>
        <button class="btn is-primary" :disabled="exporting" @click="doExport">
          {{ exporting ? '导出中…' : '导出…' }}
        </button>
      </template>
      <template v-else>
        <button class="btn" @click="requestClose">关闭</button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.saved-path {
  margin: 6px 0 10px;
  font-size: 12px;
  word-break: break-all;
  color: var(--text-1);
}

.pass-block {
  margin-top: 14px;
}

.pass-revealed {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.pass-side {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  flex: 1;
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

.pass-actions {
  display: flex;
  gap: 8px;
}

.form-error {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--el-color-danger);
}
</style>
