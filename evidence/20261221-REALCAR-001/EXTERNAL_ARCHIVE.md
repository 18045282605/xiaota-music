# 外部归档与仓库版说明（先读）

本分支 `evidence/20261221-REALCAR-001` 的回执正文（6 份 Markdown）直接入库；证据包其余文件按《本地AI实车测试提示词_v1.md》§5「大文件放外部、仓库只留摘要与小文件」放外部归档。两个 zip 均为公开 CDN 短链（必须 `curl -sL` 跟随 302；不支持 HEAD）：

| 包 | 内容 | 链接 | 字节 | sha256 |
|---|---|---|---:|---|
| 全量证据包 `20261221-REALCAR-001_full.zip` | 114 文件：全部回执 + logs + screenshots + oem + snippets + apk（`AURORA06-0.2.1-c35a42f.apk`，13,988,918 B） | https://aka.doubaocdn.com/s/UpaQDYZ060 | 30891991 | `b670f86759076fdd0cc879b2701651d0340d1ce5cdec3b399fc767331855cb65` |
| 仓库小文件树 `20261221-REALCAR-001_repo.zip` | 78 文件：全部回执 + `metrics.json` + `manifest.sha256`(77 行) + `attachments.tsv` + `oem/` 快照 + `snippets/` UI dump XML + 小日志 + 2 张裁剪图 | https://aka.doubaocdn.com/s/MY7zSODoSt | 260675 | `a367be6df599262186015348c6684669ffdd3000cc1d57ccc5a86a736c0bb7d1` |

- 下载示例：`curl -sL -o full.zip 'https://aka.doubaocdn.com/s/UpaQDYZ060'`；解压后目录为 `20261221-REALCAR-001/...`。
- `metrics.json`（schema `realcar.v1`，103 条：id/name/status/repeat/measured/artifacts/notes）、`manifest.sha256`、`attachments.tsv`（34 个 ≥100 KB 文件的 bytes+sha256）、`logs/`、`screenshots/`、`oem/`、`snippets/` 均在两个 zip 里；仓库分支只放回执正文。
- 全量 zip 内 `manifest.sha256` 为 113 项（除 manifest 自身外全部文件，含 APK 与全部大文件）；仓库小文件树 zip 内 `manifest.sha256` 为 77 项（不含 3 个被 `.gitignore` 的探针 dex 与 2 张小 PNG，均在全量 zip 内）。
- 被测 APK 另有公开地址：`https://37qvxa8lfnahgja4kr4.traesite.cn/AURORA06-0.2.1-c35a42f.apk`，sha256 `e0c14b80e669648c2daba83d983fb402833362031c38976ce1bfbf16ff5879d8`，13988918 B，v2-only 签名。
- 口径提示：本包按取证时（2026-12-21 上午）的远端状态记录——build commit `c35a42f` 当时远端不存在，main 基线 `ceb0d58`；取证后 main 已前进到 `5afe227`（0.2.2）、`feat/login-0.2.1` 指 `31fdd50`。本证据不改动任何原有文件。