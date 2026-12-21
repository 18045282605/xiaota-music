---
id: PND-AUDIO-074
title: OBS-C：咪咕曲目在搜索/收藏列表不显示时长文本（其他源均 mm:ss）
type: pending
status: todo
confidence: medium
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, ui, migu, source, duration, todo]
source: docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-C
evidence:
  - docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-C（sha256 79701637 · 23831 B）
  - t06_search1.xml · reg2_bili_find.xml（咪咕段）
related: [PND-AUDIO-063]
owner: UI 线 / 曲目列表渲染层
---

# OBS-C：咪咕曲目时长不显示

## 现象（0.2.6 / 80c8d6b，平板复验 OBS-C）

咪咕曲目在搜索结果列表 / 收藏列表**不显示时长文本**（列表行右侧留空）；网易云/QQ/酷狗/酷我/哔哩哔哩/本地 均正确显示 `mm:ss`（如 `03:48` / `00:10`）。

## 可能原因

咪咕源返回的 Track 对象 `durationMs <= 0`（或 null）；UI 渲染层直接用 `if (durationMs > 0) durationText(durationMs)` 而没有 else 分支 → 什么都不渲染。

## 建议修复

`durationMs <= 0` 时渲染 `--:--` 占位，不要让列表行缺一块。同时排查咪咕 Track 的解析逻辑是否遗漏了 `duration` 字段。

## 时间线

- 0.2.6（80c8d6b）：首次记录。
- 建议：随 0.2.7 一并修（UI 渲染层小改）。

## 验收标准

咪咕曲目在搜索/收藏/播放队列列表行均正确显示时长（`mm:ss`）或占位 `--:--`。
