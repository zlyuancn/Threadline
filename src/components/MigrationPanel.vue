<script setup lang="ts">
// 设置页的「配置迁移」面板：四个平铺动作，两进两出。
//
// 平铺而不是「导入/导出」两个按钮再选通道：这四件事用户心里就是四个独立动作，
// 抽屉里再多点一层，只会让「我要从另一台电脑搬过来」这件事变慢。
//
// 面板本身不碰数据：它只负责把四个对话框打开，并把正确的初始 tab 传进去。

import { ref } from 'vue';

import ExportMobileDialog from './ExportMobileDialog.vue';
import ImportMobileDialog from './ImportMobileDialog.vue';
import ShareLanDialog from './ShareLanDialog.vue';

const exportOpen = ref(false);
const importOpen = ref(false);
const importMode = ref<'file' | 'lan'>('file');
const shareOpen = ref(false);

function openImport(mode: 'file' | 'lan'): void {
  importMode.value = mode;
  importOpen.value = true;
}
</script>

<template>
  <div class="panel">
    <h3 class="panel-title">配置迁移</h3>
    <p class="hint" style="margin-top: 0">
      手机首次接入、电脑之间搬家，都从这里出包。四个动作两进两出：文件 ↔ 文件、局域网 ↔ 局域网。
      <strong>包一律加密</strong>——不含凭据也加密，里面仍有地址、用户名、主机指纹与服务结构。
    </p>

    <div class="migrate-list">
      <div class="migrate-row">
        <div class="migrate-text">
          <span class="migrate-name">从文件导入配置</span>
          <span class="hint" style="margin: 0">选一个 .tlmobile 文件，输口令后预览再落盘。</span>
        </div>
        <button class="btn" @click="openImport('file')">导入…</button>
      </div>

      <div class="migrate-row">
        <div class="migrate-text">
          <span class="migrate-name">从局域网地址导入配置</span>
          <span class="hint" style="margin: 0">
            粘贴另一台电脑给的地址，同一局域网内直取。
          </span>
        </div>
        <button class="btn" @click="openImport('lan')">取包…</button>
      </div>

      <div class="migrate-row">
        <div class="migrate-text">
          <span class="migrate-name">导出配置到文件</span>
          <span class="hint" style="margin: 0">生成加密文件，用微信 / 网盘 / U 盘发到另一台设备。</span>
        </div>
        <button class="btn" @click="exportOpen = true">导出…</button>
      </div>

      <div class="migrate-row">
        <div class="migrate-text">
          <span class="migrate-name">分享配置到局域网</span>
          <span class="hint" style="margin: 0">
            临时开一个入口让同一局域网内的设备直接取，取走一次即失效。
          </span>
        </div>
        <button class="btn" @click="shareOpen = true">开始分享…</button>
      </div>
    </div>

    <ExportMobileDialog v-model="exportOpen" />
    <ImportMobileDialog v-model="importOpen" :mode="importMode" />
    <ShareLanDialog v-model="shareOpen" />
  </div>
</template>

<style scoped>
.migrate-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-top: 6px;
}

.migrate-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 0;
  border-top: 1px solid var(--border-1, rgba(127, 127, 127, 0.16));
}

.migrate-row:first-child {
  border-top: none;
}

.migrate-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.migrate-name {
  font-size: 13px;
  color: var(--text-1);
}

.migrate-row .btn {
  flex: none;
}
</style>
