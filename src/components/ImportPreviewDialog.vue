<script setup lang="ts">
// 导入预览：解密成功后的**确认页**。落盘发生在点「确认导入」之后。
//
// 为什么这一步不能省：合并规则是「包里出现的服务器整台替换」，
// 直接覆盖会把本地后来改过的服务与凭据悄悄冲掉。用户必须在落盘前看到会动哪几台。
//
// 「保留」那一行必须显示——否则用户会以为导入是整体替换，导完发现另一台机器还在。

import type { BundlePreview } from '../api/types';

defineProps<{
  preview: BundlePreview;
  busy: boolean;
}>();

const emit = defineEmits<{ cancel: []; confirm: [] }>();
</script>

<template>
  <div class="preview">
    <p class="hint" style="margin-top: 0">
      配置来自 {{ preview.generated_at }}（客户端 {{ preview.app_version }}）。
      确认后按下表落盘，<strong>覆盖不可撤销</strong>。
    </p>

    <ul class="diffs">
      <li>
        <span class="tag tag-add">新增</span>
        <span class="count">{{ preview.added.length }} 台</span>
        <span class="names">{{ preview.added.join('、') || '—' }}</span>
      </li>
      <li>
        <span class="tag tag-replace">覆盖</span>
        <span class="count">{{ preview.replaced.length }} 台</span>
        <span class="names">{{ preview.replaced.join('、') || '—' }}</span>
        <p v-if="preview.replaced.length" class="sub">
          将替换这些服务器的全部服务与凭据（包里没带凭据时沿用本机已有的）。
        </p>
      </li>
      <li>
        <span class="tag tag-keep">保留</span>
        <span class="count">{{ preview.kept.length }} 台</span>
        <span class="names">{{ preview.kept.join('、') || '—' }}</span>
        <p class="sub">本地有、包里没有的服务器不受影响。</p>
      </li>
      <li v-if="preview.credentials > 0">
        <span class="tag tag-cred">凭据</span>
        <span class="count">{{ preview.credentials }} 条</span>
        <span class="names">随包带来，落盘后重新加密保存</span>
      </li>
    </ul>

    <p v-if="preview.disconnects.length" class="warn">
      将断开并按其新配置重连：{{ preview.disconnects.join('、') }}
    </p>

    <div class="actions">
      <button class="btn" :disabled="busy" @click="emit('cancel')">取消</button>
      <button class="btn is-primary" :disabled="busy" @click="emit('confirm')">
        {{ busy ? '导入中…' : '确认导入' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.diffs {
  list-style: none;
  margin: 12px 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.diffs > li {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.tag {
  flex: none;
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 10px;
  border: 1px solid transparent;
}

.tag-add {
  color: var(--el-color-success);
  border-color: var(--el-color-success);
}

.tag-replace {
  color: var(--el-color-warning);
  border-color: var(--el-color-warning);
}

.tag-keep {
  color: var(--text-2);
  border-color: var(--border-1, rgba(127, 127, 127, 0.4));
}

.tag-cred {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.count {
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}

.names {
  font-size: 12px;
  color: var(--text-2);
  word-break: break-all;
}

.sub {
  flex-basis: 100%;
  margin: 2px 0 0 0;
  font-size: 12px;
  color: var(--text-2);
}

.warn {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--el-color-warning);
}

.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
