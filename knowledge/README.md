# 知识总库（knowledge/）

> 归档日期：2026-12-20 ｜ 范围：阿维塔 06 车机项目全量已学知识——从 HMI/3D/控车/副屏/导航，到座舱音频、原厂 DSP、3DA 协议、三家音源、云屿音乐落地版本，再到 QQ 音乐车机版拆包 / 改包 / 卡片线。
>
> 这里放的是**过程知识与原始材料**；正式结论与证据条目仍归 `db/`（机器索引 `db/index.json`）维护。两者交叉引用，不互相覆盖。

## 怎么读

| 想了解… | 先看 |
|---|---|
| 一共做过哪些线、每条线到哪一步 | `01-project-map.md` |
| 云屿音乐（CloudIsle）现在长什么样、每个版本做了什么 | `02-cloudisle-playbook.md` |
| 原车音频架构、25 喇叭/3DA/原厂 SDK 可写参数、自研 DSP 调音口径 | `03-cockpit-audio-and-dsp.md` |
| 三音源接口、登录、音质档位、QQ Q001/Q003/Q005 实测、酷狗风控 | `04-sources-and-qq-tiers.md` |
| QQ 音乐车机版 3.18 音效链、音效注入路线、改包与卡片桥接 | `05-qq-car-injection-card.md` |
| 空间音频边界、开源参考工程、f0lock 动态 EQ | `06-spatial-and-dsp-references.md` |
| 方法论、取证套路、装车命令、踩过的坑 | `07-methodology-and-pitfalls.md` |
| 原始备忘原样保留（13 篇音频/调音文稿） | `archive/audio-notes/` |
| CloudIsle README / AVTR-AUDIO / 4 篇 docs 原文 | `archive/cloudisle-docs/` |
| QQ 3.18 / 卡片线 / 改包流水线原文 | `archive/qq-card/` |
| 播放器底座选型与音乐线交付原文 | `archive/player-selection/` |
| 通用座舱知识库（39 张表、约 2659 条，可读 Markdown 导出） | `cockpit/README.md` |

## 目录结构

```text
knowledge/
├── README.md                          ← 本文件
├── 01-project-map.md                  ← 全项目地图（所有学过的线）
├── 02-cloudisle-playbook.md           ← 云屿音乐落地总账（含当前 496 代码口径）
├── 03-cockpit-audio-and-dsp.md        ← 座舱音频硬件 / 原厂 / 自研 DSP / 3DA
├── 04-sources-and-qq-tiers.md         ← 三音源与音质实测
├── 05-qq-car-injection-card.md        ← QQ 车机版音效链 / 注入 / 改包 / 卡片
├── 06-spatial-and-dsp-references.md   ← 空间音频与开源参考
├── 07-methodology-and-pitfalls.md     ← 方法论 / 证据口径 / 常用命令
├── archive/
│   ├── audio-notes/                   (13 篇原始备忘，含 49KB 全量音频总结报告)
│   ├── cloudisle-docs/                (cloudisle README、AVTR-AUDIO、4 篇 docs)
│   ├── qq-card/                       (QQ 3.18 进度、改包可复用知识、handoff 6 篇)
│   └── player-selection/              (底座选型、LingMusic 裁决、音乐线交付)
└── cockpit/
    ├── README.md                      ← 通用座舱知识库说明与表索引
    ├── 卡片线知识点_逻辑导出.md         ← 卡片线相关条目逻辑导出
    ├── 原库说明.md                     ← 原库自带的说明
    ├── tables/*.md                    ← 39 张表的逐条可读导出（自动生成）
    └── 阿维塔座舱知识库.db             ← SQLite 原库（1.3MB；本仓库只保留可读导出，原库在本地留档）
```

## 与 `db/` 的分工与更新约定

- **`db/`**：一条结论一条目，有状态（verified / unverified / not_tested / todo）、证据、日期，走 `db/schema.md` 规范，增改必须同 commit 更新 `db/index.json`。
- **`knowledge/`**：面向人（和 AI）读的总账、方法与原始材料归档。新的实测如果要成为长期事实，仍应落到 `db/` 并在本目录总账里补一行指针。
- 原始归档不静默改写旧结论：被推翻的结论在 `db/` 里标「已被 <ID> 推翻」；`knowledge/` 文档在段首标「截至 2026-12-20 口径」。
- 不写入任何密钥、Cookie、token、手机号、keystore 口令。归档材料中涉及的 keystore 仅记录了结论，不含凭证文件。

## 当前事实速查（截至 2026-12-20）

- 仓库：`github.com/18045282605/xiaota-music`；`db/index.json` 共 **72 条**（verified 37 / unverified 4 / not_tested 13 / todo 18）。
- 云屿音乐最新：`com.cloudisle.music` versionCode **496** / `1.9.8-own.496`（工作区未提交改动待打 tag/入库；495/496 已装平板实测）。
- 音源面板：网易 10 档、QQ 仅 Q001「全景声 5.1」、酷狗 5 档（`super/res/sq/hq/128`，面板母带/SQ 两槽）。
- QQ 实测：Q001 真 5.1 FLAC（6ch/44.1k/16bit）优先；Q003「7.1.4」是 5.1 + 3 对重复/派生声道，不追；Q000 是 2ch 双耳成品。
- 原厂层：`AudioControlManagerAdvanced` / `EqualizerManager` 等 SDK 反射可写；`AudioEffect` session 0 / `AudioSystem.setParameters` / root / 改包白名单全部判死。
- 3DA：AudioTrack ENC=1001、12ch、`bus10_3da_out`、magic `0xFFFFAF3D`、metadata 19824B + 1024 帧 payload；协议已通到 MCR metadata 层，真喇叭出声与 12ch 映射仍待 `probe18`。
