<script setup lang="ts">
// 二维码渲染：只负责「字符串 → 一张能扫的图」，不含任何迁移语义。
//
// 为什么用内联 SVG 而不是 canvas：SVG 随窗口缩放不糊，深色主题下也不需要重绘；
// 白底是必须的——二维码的反色识别在多数扫码器上并不可靠。

import { computed } from 'vue';

import { qrSvg } from '../models/qr';

const props = withDefaults(
  defineProps<{
    value: string;
    /** 显示边长（px）。二维码本身按 viewBox 铺满，不因缩放失真。 */
    size?: number;
    label?: string;
  }>(),
  { size: 176, label: '二维码' },
);

const svg = computed(() => {
  if (!props.value.trim()) {
    return '';
  }
  try {
    return qrSvg(props.value);
  } catch {
    return '';
  }
});
</script>

<template>
  <div
    class="qr-box"
    :style="{ width: `${size}px`, height: `${size}px` }"
    role="img"
    :aria-label="label"
  >
    <!-- eslint-disable-next-line vue/no-v-html -- 内容来自本地生成器，不是用户 HTML -->
    <div v-if="svg" class="qr-svg" v-html="svg" />
    <span v-else class="qr-empty">二维码无法生成</span>
  </div>
</template>

<style scoped>
.qr-box {
  display: grid;
  place-items: center;
  padding: 6px;
  background: #fff;
  border-radius: 8px;
  flex: none;
}

.qr-svg,
.qr-svg :deep(svg) {
  width: 100%;
  height: 100%;
  display: block;
}

.qr-empty {
  font-size: 12px;
  color: #666;
}
</style>
