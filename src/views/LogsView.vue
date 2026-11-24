<script setup lang="ts">
// 日志页：核心 / 助手两个来源 + 一键导出。
//
// 读取走助手（`list_log_files` / `read_log_file`）而不是核心 `/logs`：
// 「核心起不来」正是最需要日志的时候，那时核心自己的 HTTP 接口是死的。
// 浏览器调试（无 Tauri）退回核心 `/logs`，只能看核心最新一份，也没有导出。

import { computed, onMounted, onUnmounted, ref } from 'vue';
import { ElMessage } from 'element-plus';

import { runtimeApi } from '../api';
import { ApiFailure } from '../api/client';
import { exportLogs, isTauri, listLogFiles, readLogFile, type LogFiles } from '../api/native';
import { emptyText, fileLabel, sourceHint, viewingText, type LogSource } from '../models/logs';

const tauri = isTauri();

const source = ref<LogSource>('core');
const files = ref<LogFiles>({ core: [], agent: [] });
const file = ref('');
const tail = ref(200);
const lines = ref<string[]>([]);
const truncated = ref(false);
/** 读某一份文件失败（最常见：刚好跨天/轮转，选中的那份没了）。 */
const error = ref('');
/** 读清单失败：与内容错误分开，否则一次成功的内容读取会把它抹掉。 */
const filesError = ref('');
const loading = ref(false);
const exporting = ref(false);

const available = computed(() => (source.value === 'core' ? files.value.core : files.value.agent));

let contentTimer: number | undefined;
let filesTimer: number | undefined;

function message(e: unknown): string {
  if (e instanceof ApiFailure) {
    return e.message;
  }
  return e instanceof Error ? e.message : String(e);
}

async function loadFiles(): Promise<void> {
  if (!tauri) {
    return;
  }
  try {
    files.value = await listLogFiles();
    filesError.value = '';
  } catch (e) {
    filesError.value = message(e);
  }
}

async function load(): Promise<void> {
  // 窗口在后台时不必每 3 秒读一次文件；回来等下一次轮询即可。
  if (document.hidden || loading.value) {
    return;
  }
  loading.value = true;
  try {
    if (tauri) {
      if (available.value.length === 0) {
        lines.value = [];
        file.value = '';
        truncated.value = false;
        error.value = '';
        return;
      }
      // 跨天或轮转后，原先选中的那份可能已经不在了：落到该来源最新一份。
      if (!available.value.includes(file.value)) {
        file.value = available.value[0];
      }
      const res = await readLogFile(file.value, tail.value);
      lines.value = res.lines;
      truncated.value = res.truncated;
    } else {
      const res = await runtimeApi.logs(tail.value);
      lines.value = res.lines;
      truncated.value = res.truncated;
    }
    error.value = '';
  } catch (e) {
    error.value = message(e);
    // 读失败多半是文件刚被轮转：立刻重取清单，别等 15 秒那一拍。
    if (tauri) {
      void loadFiles();
    }
  } finally {
    loading.value = false;
  }
}

/** 换来源时文件清单也换了一套：直接落到新来源最新一份。 */
async function onSourceChange(): Promise<void> {
  file.value = available.value[0] ?? '';
  await load();
}

async function doExport(): Promise<void> {
  exporting.value = true;
  try {
    const path = await exportLogs();
    if (path) {
      ElMessage.success(`日志已导出到 ${path}`);
    }
  } catch (e) {
    ElMessage.error(`导出失败：${message(e)}`);
  } finally {
    exporting.value = false;
  }
}

onMounted(async () => {
  if (tauri) {
    await loadFiles();
    filesTimer = window.setInterval(() => {
      if (!document.hidden) void loadFiles();
    }, 15000);
  }
  await load();
  contentTimer = window.setInterval(() => void load(), 3000);
});

onUnmounted(() => {
  if (contentTimer) window.clearInterval(contentTimer);
  if (filesTimer) window.clearInterval(filesTimer);
});
</script>

<template>
  <div class="panel">
    <div class="log-head">
      <h3 class="panel-title">日志</h3>
      <div class="log-tools">
        <el-radio-group v-if="tauri" v-model="source" size="small" @change="onSourceChange">
          <el-radio-button value="core">核心</el-radio-button>
          <el-radio-button value="agent">助手</el-radio-button>
        </el-radio-group>
        <el-select
          v-if="tauri"
          v-model="file"
          size="small"
          style="width: 220px"
          placeholder="选择文件"
          @change="load"
        >
          <el-option
            v-for="name in available"
            :key="name"
            :value="name"
            :label="fileLabel(source, name)"
          />
        </el-select>
        <el-select v-model="tail" size="small" style="width: 120px" @change="load">
          <el-option :value="100" label="最近 100 行" />
          <el-option :value="200" label="最近 200 行" />
          <el-option :value="1000" label="最近 1000 行" />
        </el-select>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="tauri" size="small" :loading="exporting" @click="doExport">
          导出日志
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="filesError || error"
      type="error"
      :closable="false"
      show-icon
      :title="filesError || error"
    />

    <div class="log-view">{{ lines.length ? lines.join('\n') : emptyText(source) }}</div>
    <p class="hint">
      {{ tauri ? viewingText(source, file) : '浏览器调试：核心最新一份' }} ·
      {{ truncated ? '已截断，仅显示尾部' : '已显示全部' }} · 每 3 秒自动刷新
      <template v-if="tauri"> · {{ sourceHint(source) }}导出会合并核心 7 天与助手 3 份</template>
    </p>
  </div>
</template>
