# 实车测试回执（正式版）· 20261221-REALCAR-001

| 项 | 值 |
|---|---|
| 回执日期 | 2026-12-21 |
| 设备 | 阿维塔 06 · R3258H241597 · Android 12 / API 31 · 无 root · 活跃用户 12 |
| 被测包 | com.xiaota.aurora06 · 0.2.1 · versionCode 3 · build c35a42f（远端不存在）· main ceb0d58 |
| APK sha256 | e0c14b80e669648c2daba83d983fb402833362031c38976ce1bfbf16ff5879d8（13988918 B） |
| 用例总数 | 103（RC-001～RC-953） |
| 结果 | PASS 20 · FAIL 1 · BLOCKED 22 · NOT_RUN 60 |
| 发布闸门 | **BLOCKED** |

## 完成事项
1. RC-00 准入全做：HDB 直装 user12、3 次冷启 1687/1414/1368 ms、原厂初始快照 3 次一致并 JSON 化、独占窗口检查、logcat 8M + stayon（无 screenrecord 已记录）。
2. 3DA 路由实测：建轨参数 enc=1001/sr=48000/ch=12/mask 0xB58FC/HAL 0x2D63F/包 44472 B；AudioFlinger 3DA DIRECT 线程正常写帧。
3. 自检：引擎自检 3/3 通过（~3.05–3.1 s / 183–186 frames）；首次冷启首测「未通过」已记。
4. 播放链路：咪咕 极高 320k 播放、进度连续、下一首网易云 NO_STREAM、哔哩哔哩兜底失败、切后台保持、回前台连续。
5. 音量 0..39 设/读一致；pm clear 冷启 1686 ms；原厂前后快照 245 行一致；被测包 0 崩溃/0 ANR。
6. 证据：manifest.sha256、attachments.tsv、metrics.json 已落盘（见 EXTERNAL_ARCHIVE.md）。

## 未完成（影响放行）
- RC-40x（12）原厂 SDK 未集成；RC-30x（13+1）16ch 未合入；RC-801–812 声学无设备；RC-206/701–705 长稳未排；RC-601–610 中断矩阵依赖 HUM。
- RC-001 源码锁定：build commit c35a42f 远端缺失。
- RC-952 闸门脚本本机不存在，未跑。

## 缺陷
| ID | 级别 | 摘要 |
|---|---|---|
| ISSUE-01 | P1 | 冷启/自检后 ~1.8–3 s onAudioException -1003 → AT::remove（3 冷启 + 3 自检 + pm clear 必现） |
| ISSUE-02 | P2 | 首次进调音页「自检：未通过」，重测 3/3 通过 |
| ISSUE-03 | P1 | 原厂 SDK 未集成（factorySdkAvailable=false，“平板/无 HMS”）+ 16ch 未合入 |
| ISSUE-04 | P2 记录 | 未登录网易云 NO_STREAM 提示正确（非缺陷） |
| ISSUE-05 | P2 | 播放页缺路由胶囊（RC-106 FAIL） |
| ISSUE-06 | P3 环境 | overlay 自复活抢焦点；pet 每 5 s piid:991 |

## 车机终态
- com.xiaota.aurora06：force-stop + pm clear，仍安装。
- 原厂快照：与初始一致（RC-908）。
- /data/local/tmp：保留 aurora06-0.2.1.apk、directinstallhdb.dex、audioprobe.dex、audioprobe2.dex；已删 RC-908_snapshot.*。
- com.avatar06.overlay：force-stop（恢复：`am start --user 12 -n com.avatar06.overlay/.OverlayActivity`）。

## 交付物
仓库分支：`README.md`、`runbook.md`、`summary.md`、`receipt.md`、`issues.md`、`db-suggestions.md`、`EXTERNAL_ARCHIVE.md`；外部 zip：`metrics.json`、`manifest.sha256`、`attachments.tsv`、`docs/`、`apk/`、`logs/`、`oem/`、`screenshots/`、`snippets/`。

**结论**：开发自测版可用；**不满足发布准入**。下一步：修 ISSUE-01 → 冷启 5 次 + 首测复验；补播放页胶囊；推 c35a42f 到远端；排带校准麦/会员账号/40 min 窗口的复测。
