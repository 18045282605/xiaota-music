# 证据包 · 20261221-REALCAR-001 · 阿维塔 06 实车准入 · 0.2.1

阿维塔 06 车机 `R3258H241597`（Android 12 / API 31，无 root，user 12）上 `com.xiaota.aurora06` 0.2.1（versionCode 3 / build c35a42f / APK sha256 `e0c14b80…5879d8`）的实车准入与验收证据。

> 仓库分支只放 6 份回执正文；`metrics.json`、`manifest.sha256`、`attachments.tsv`、logs/screenshots/oem/snippets 与 APK 在外部归档，链接与校验值见 `EXTERNAL_ARCHIVE.md`。

## 先看哪几份

| 文件 | 内容 |
|---|---|
| `summary.md` | 主回执：完成度、关键实测、FAIL/BLOCKED/NOT_RUN、修复建议/原因分析/后续指导 |
| `receipt.md` | 一页版正式回执 |
| `runbook.md` | 复现/回退/取证命令（HDB 直装、冷启计时、原厂快照、清理） |
| `issues.md` | 问题单 ISSUE-01…06（含日志摘录） |
| `db-suggestions.md` | 知识库建议 PND-AUDIO-063…068（只建议不改库） |
| `EXTERNAL_ARCHIVE.md` | 外部归档 zip 链接/字节/sha256 与仓库版说明（先读） |
| `metrics.json`（zip 内） | 机读结果（schema `realcar.v1`，103 条用例） |
| `manifest.sha256`（zip 内） | 逐文件 sha256（`sha256sum -c` 可校验） |
| `attachments.tsv`（zip 内） | ≥100 KB 大文件登记（path / bytes / sha256 / note，34 项） |

## 结果速览

**PASS 20 · FAIL 1 · BLOCKED 22 · NOT_RUN 60 = 103 · 发布闸门 BLOCKED**

- PASS：RC-002/003/005/006、101/102/107、201/207、311、506/510/512、609、706、904/905/908、951/953
- FAIL：RC-106（播放页无路由胶囊，ISSUE-05）
- BLOCKED：RC-001/004、202/203/204、312、502/503/515、801–812、952
- NOT_RUN：其余 60 条，原因见 `summary.md` §4

## 证据目录结构（全量包）

```
20261221-REALCAR-001/
├── README.md / runbook.md / summary.md / receipt.md / issues.md / db-suggestions.md / EXTERNAL_ARCHIVE.md
├── metrics.json / manifest.sha256 / attachments.tsv / build_metrics.ps1
├── apk/          AURORA06-0.2.1-c35a42f.apk（被测包原件，13.34 MB）
├── docs/         checklist.md（RC 清单 103 条）/ prompt.md（测试提示词）
├── logs/         adb 原始输出与 logcat 摘录（46 个）
├── oem/          原厂只读快照 r1/r2/r3 + 解析 JSON + parse_snapshot.py + 终态快照（RC-003/908）
├── screenshots/  screencap PNG（冷启 3、五页、自检 3、切歌、切后台、清数据、裁剪图等 23 张）
└── snippets/     uiautomator dump XML、直装/只读探针 dex（directinstallhdb / audioprobe / audioprobe2）
```

## 校验

```bash
unzip 20261221-REALCAR-001_full.zip && cd 20261221-REALCAR-001 && sha256sum -c manifest.sha256
```

## 关键事实

- 设备 R3258H241597 / ICHU3200E16-ADV / Android 12 API 31 / user 12 / uid 1210268
- APK 13988918 B，sha256 `e0c14b80e669648c2daba83d983fb402833362031c38976ce1bfbf16ff5879d8`，v2-only → HDB 直装
- main 基线 `ceb0d58b9f5800acb66b80d93b1d9f309fe9beab`；build commit `c35a42f` 远端不存在
- 冷启 1687/1414/1368 ms（清数据后 1686 ms）；自检 3/3 通过（~3.05–3.1 s）；原厂快照前后 245 行一致
- 已知问题：ISSUE-01（P1，冷启/自检后 -1003 摘轨）、ISSUE-02（P2，首测未通过）、ISSUE-03（P1，原厂 SDK 未集成/16ch 未合入）、ISSUE-05（P2，播放页缺胶囊）、ISSUE-06（P3，环境噪声）
