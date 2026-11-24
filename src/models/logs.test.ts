import { describe, expect, it } from 'vitest';

import { emptyText, fileLabel, sourceHint, sourceLabel, todayText, viewingText } from './logs';

describe('logs 展示口径', () => {
  it('本地日期是补零的 YYYY-MM-DD', () => {
    expect(todayText(new Date(2026, 0, 5))).toBe('2026-01-05');
    expect(todayText(new Date(2026, 10, 24))).toBe('2026-11-24');
  });

  it('核心文件显示日期，今天单独标注', () => {
    expect(fileLabel('core', 'core-2026-11-24.log', '2026-11-24')).toBe('今天（2026-11-24）');
    expect(fileLabel('core', 'core-2026-11-23.log', '2026-11-24')).toBe('2026-11-23');
  });

  it('助手文件显示轮转位次', () => {
    expect(fileLabel('agent', 'agent.log')).toBe('当前（agent.log）');
    expect(fileLabel('agent', 'agent.log.1')).toBe('上一份（agent.log.1）');
    expect(fileLabel('agent', 'agent.log.2')).toBe('上上份（agent.log.2）');
  });

  it('不认识的文件名原样显示，不留空白选项', () => {
    expect(fileLabel('core', 'weird.log', '2026-11-24')).toBe('weird.log');
    expect(fileLabel('agent', 'agent.log.9')).toBe('agent.log.9');
  });

  it('来源文案与空状态各自成立', () => {
    expect(sourceLabel('core')).toBe('核心');
    expect(sourceLabel('agent')).toBe('助手');
    expect(sourceHint('core')).toContain('7 天');
    expect(sourceHint('agent')).toContain('轮转');
    expect(emptyText('core')).toContain('暂无核心日志');
    expect(emptyText('agent')).toContain('暂无助手日志');
  });

  it('底部提示带上当前文件', () => {
    expect(viewingText('core', 'core-2026-11-24.log')).toBe('核心日志 · core-2026-11-24.log');
    expect(viewingText('agent', '')).toBe('助手');
  });
});
