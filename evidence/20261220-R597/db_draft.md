# DB Draft · 20261220-R597

> 本窗口对 `db/` 的变更已随 main 历史提交推送；本文件仅登记映射与本次 PR 的证据引用修订。AI 读取仍以 `db/README.md` → `db/index.json` 为准。

## 1. 已新增 / 修订条目

| DB ID | 文件 | 状态 | 本窗口变更 |
|---|---|---|---|
| `MEA-20261220-06` | `db/measured/MEA-20261220-06-builtinmic-eq-ab.md` | `verified` | 新增：P0 #2 双路径 EQ A/B（6 条 PCM），s2 屏蔽用户 EQ、s1 双路径声学等效 |
| `MEA-20261220-07` | `db/measured/MEA-20261220-07-surround-5modes-builtinmic.md` | `verified` | 新增：P0 #2b 五态 surround 指纹 + 逐态 EQ 门控（13 条 PCM） |
| `CON-AUDIO-022` | `db/verified/CON-AUDIO-022-surround-gates-eq.md` | `verified` | 新增：surround 门控 EQ；s1 双路径等效 |
| `CON-AUDIO-023` | `db/verified/CON-AUDIO-023-eq-active-only-s1.md` | `verified` | 新增：用户 9 段 EQ 仅 `surround=1` 生效，s2/s3/s5/s7 全部屏蔽 |
| `CON-AUDIO-005` | `db/unverified/CON-AUDIO-005-readback-snapshot-not-effective.md` | `unverified`（已推翻） | 标记「读回≠后级生效 / 只有 basic 生效」归因被推翻 |
| `CON-AUDIO-004` | `db/verified/CON-AUDIO-004-factory-dsp-hybrid.md` | `verified` | 修订：防原厂 EQ 叠加前提仅在非 s2 成立 |
| `MEA-20261220-02` | `db/measured/MEA-20261220-02-full2-factory-overlay.md` | `verified` | 修订：G2 1:1 实为 s1 下测得；G0 <0.16 dB 为 s2 屏蔽 |
| `PND-AUDIO-005` / `PND-AUDIO-023` / `PND-AUDIO-014` | `db/not-tested/PND-AUDIO-005-p0-2b-surround-retest.md`、`db/not-tested/PND-AUDIO-023-b8-highfreq-verify.md`、`db/todo/PND-AUDIO-014-hybrid-engine-pin-restore.md` | 原状态 | 修订：五态门控结果回填，剩余待办为重复性/校准麦/>10 kHz |
| `PND-AUDIO-006` | `db/verified/PND-AUDIO-006-customize-write-then-measure.md` | `verified` | 已闭环（写入后测量已由 MEA-06 完成） |
| `PND-AUDIO-004` | `db/not-tested/PND-AUDIO-004-short-tone-localization.md` | 未闭环 | P0 #1 短音定位仍需人在车内听音填 `tones_sheet.csv` |

## 2. 本次 PR 对已有 DB 条目的修订

- 上述 4 个新增条目（`MEA-20261220-06`、`MEA-20261220-07`、`CON-AUDIO-022`、`CON-AUDIO-023`）的 `evidence:` 字段改为引用本证据目录（`evidence/20261220-R597/…`）与外部归档 `20261220-R597_raw.zip`（URL + 整包 sha256），移除本机用户名路径，符合规范 §7.4 脱敏。
- 修正 `MEA-20261220-07` 中 `logcat_eq_gate_s3s5s7.txt` 的 sha256 笔误：`…0472e6f63ca…` → `…0472e6f4b63ca…`（与 `manifest.sha256`、`attachments.tsv` 一致）。
- `db/index.json` 的 ID、状态、计数不变（`validate`：total 62，missing []，counts `verified 34 / unverified 4 / not_tested 11 / todo 13`）。

## 3. 提交与验证

- 历史提交（main）：`62b6f61`（P0 #2 A/B + 新条目）、`9170a42`（P0 #2b 五态 + CON-023）。
- 本证据分支：`evidence/20261220-R597`；建议合并后删除分支。
- 证据定位：`evidence/20261220-R597/README.md`、`summary.md`、`metrics.json`、`attachments.tsv`、`manifest.sha256`。

## 4. 仍未闭环（对应 db）

| DB ID | 内容 | 阻塞条件 |
|---|---|---|
| `PND-AUDIO-004` | P0 #1 12 路短音定位（听音回填 `tones_sheet.csv`） | 需人在车内 |
| `PND-AUDIO-005` | 五态重复性 2–3 次 + U7Pro 校准麦 + 手机同位置 | 校准麦/人员到位 |
| `PND-AUDIO-023` | b8 16k / >10 kHz 外部麦复核 | 外部校准麦 |
| `PND-AUDIO-031` | `db/todo/PND-AUDIO-031-mapping-delay-alignment-acceptance.md`：12 路→25 喇叭物理映射、延时对齐验收 | 需实车逐路/相位测量 |
| P0 #2 待改造项 | `run_p0_2.py` 旧五态脚本按 s2 屏蔽结论改造 | 代码任务，可离线 |
| 150 包自检 / 12ch 回采 / 30 分钟长稳 | 本轮 window 未测 | 需专项窗口 |
