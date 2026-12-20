# 04 · 三音源接口与音质档位实测

> 截至 2026-12-20。正式条目见 `db/verified/CON-AUDIO-024`、`CON-AUDIO-025`、`db/measured/MEA-20261220-08`、`db/not-tested/PND-AUDIO-038~041` 等；原始长文见 `archive/audio-notes/QQ高品取流与空间渲染选型_20261213.md`、`云屿三音源改造说明_20261213.md`。

## 1. 三家音源一览

| 音源 | 代号 | 登录 | 取流接口（云屿内） | 现状 |
|---|---|---|---|---|
| 网易云音乐 | `ne` | 扫码（weapi/eapi，Cookie 存 App 私有 DataStore） | `/api/song/enhance/player/url/v1` 换临时直链 | 最稳；十档全；非会员夹到 320k |
| QQ 音乐 | `qq` | 扫码（`QqQrLogin`，需 `p_skey`） | web `musicu.fcg` / vkey 逐级换临时地址 | 能取流；风控 104009 视出口 IP；只保留 Q001 面板 |
| 酷狗音乐 | `kg` | 无会员账号；`KgApi.login()` 留接口 | `songsearch.kugou.com/song_search_v2` 搜索通；`play/songinfo` / `yy/index.php` 取流返回 err_code 30020 | 只能搜；取流被 SSA 风控拦，可失败路径 `KgStreamBlocked` |

实现细节：

- URI 统一 `cloudisle://track/{source}/{id}`，由 `NcmDataSourceFactory` 按 source 分派。
- ID 区间：网易正数；QQ `−900_000_000_000` 起递减；酷狗 `−800_000_000_000` 起递减；负数 id 不能单独判 QQ（493 修）。
- 搜索三家并行、各自 `runCatching`，结果按 网易→QQ→酷狗 顺序拼接；设置里每家独立开关，至少保留一家。
- 登录态/歌单/书签按 source 分键存储（SessionStore / AppSettings）；账号页按当前音源只亮对应登录面板。

## 2. 音质档位总表

### 网易云（`Quality`，10 档，rank 11→2）

| key | 界面名 | 规格/权益 | 标记 |
|---|---|---|---|
| `vivid` | 臻音全景声 | Audio Vivid 最高 7.1.4 · SVIP | 空间/无损 |
| `dolby` | 杜比全景声 | Dolby Atmos · SVIP（镜像曲库少，无资源自动降级） | 空间/无损 |
| `jymaster` | 超清母带 | 192kHz/24bit 2ch · SVIP | 最高/无损 |
| `sky` | 沉浸环绕声 | 44.1k/16bit 5.1/2ch（AI 上混多声道）· SVIP | 空间/无损 |
| `jyeffect` | 高清臻音 | 96kHz/24bit 2ch · VIP（双声道，不是环绕/对象） | 无损 |
| `hires` | 高解析度无损 | 48–192kHz/24bit · VIP | 无损 |
| `lossless` | 无损 SQ | 44.1–48kHz/16bit · VIP | SQ |
| `exhigh` | 极高 HQ | 320kbps · 免费最高 | 免费 |
| `higher` | 较高 | 192kbps（客户端已隐去，兜底） | 免费 |
| `standard` | 标准 | 128kbps | 免费 |

- 面板槽（491 起）：`母带 / 臻音全景声 7.1.4 / 沉浸环绕 5.1 / 杜比全景声 / SQ`。
- 服务端对无该档资源的歌自动返回可播档（匿名测 vivid/dolby → exhigh），实际命中由 `reportActualQuality` 回写。
- 非会员经 `Entitlement.clampQuality` 夹到 320k；默认档：手机版 `jymaster`、车机版 `lossless`（`clampNeCar` 把 jymaster/sky 夹到 hires）。
- 待验：vivid/sky 真会员实取核验（PND-AUDIO-038，历史 vipType=0 被降 exhigh）。

### QQ 音乐（最终口径：只留 Q001）

| key | 名称 | 实测/结论 | 当前状态 |
|---|---|---|---|
| `Q001` | 臻品全景声 5.1 | **真 5.1 FLAC**：5.1 side / 44.1kHz / 16bit，6 声道原生解码稳定（2026-12-19《晴天》80,437,198B、《向野》75,031,406B） | **唯一面板槽**，默认档；真车 3DA 首选 |
| `Q000` | 旧臻品全景声 | 44.1k/2ch/16bit 双耳成品；L/R 相关 0.8991（前 30s）/0.862（全曲），sha256 `eece87f0…2b7234` | 下线 |
| `Q003` | 臻品全景声 7.1.4 | 12ch Ogg Vorbis，**不是真 7.1.4**：c6=c7、c8=c9、c10=c11 逐样本 max abs diff=0，SVD 秩仅 9；c8–c11 仅 −64.47/−71.17 dBFS；前六路占 93.3%；30s WAV sha256 `d086839e…f7f9e9` | 下线；不引入 GPLv3 ffmpeg-kit 软解 |
| `Q005` | 臻品全景声 4.0 | Ogg；测试曲 CDN 404 / 权限码 104003，未取到真实流 | 下线；待验（PND-AUDIO-040） |
| DTS:X / 杜比 / `D101` / `D009` / `D005` / `DT03` | — | 当轮 404/104003，或回落 SQ | 下线 |
| `A000` | APE | 接口给 purl 但 CDN 404 | 下线 |
| `F000` | SQ（FLAC 无损） | 兜底 | 不进面板，仅 Q001 无资源/非会员时静默下探 |
| `M800` / `M500` | HQ 320k / 128k | 兜底 | 不进面板 |

Q003 复核附带结论（MEA-20261220-08）：

- 原始 Q003 2ch 响度约 **−21.0 LUFS**，同曲 SQ 为 **−9.5 LUFS**，差约 11.5 LU；补 +10dB 才到 −11.3 LUFS 与 SQ 同水平。
- 477 版链路：下载 3.4s + ffmpeg 转码 2.5s ≈ 6s 起播；为它引入 GPLv3 ffmpeg-kit 并做 12 声道软解，收益很低。
- 样本：q003_12ch_30s.wav 31,752,078B；q003_8ch 5,562,278B；q003_2ch 4,074,191B。
- 当前平板（489）`qqProbe` 返回 `104009 invalidq`（账号/出口风控），所以复核用旧样本；要补测 Q005 等需在云屿重新扫码恢复 QQ 登录态后换 2–3 首歌抽检。

**用户拍板（2026-12-20）**：车机端 QQ 音乐 5.1（Q001）最合适，其余无用的档位全部删掉，反正也不选。→ 490 起已执行：面板只剩 Q001，Q000/Q003/Q005/DTS/杜比/A000 下线。

### 酷狗音乐（5 档）

| key | 名称 | 说明 |
|---|---|---|
| `super` | 超品臻音 | SuperFileHash，Hi-Res 24bit · 需会员 |
| `res` | 臻音 | ResFileHash，Hi-Res |
| `sq` | 无损 SQ | SQFileHash，16bit FLAC · 需会员 |
| `hq` | 高品 | HQFileHash，320kbps 免费最高 |
| `128` | 128k | FileHash，MP3 128 免费 |

- 搜索签名：`md5(secret + 参数按 key 排序直接拼接 + secret)`，**不能用 `&` 连接**，带分隔符一律拒。
- 一次搜索给 5 个独立 hash（Super/Res/SQ/HQ/File），正好对五档；`rankSongs` 曾阻塞主线程（493 修）。
- 取流风控：`play/songinfo`、`yy/index.php` 返回 `err_code 30020`，data 只给 `SSA-HMID/SSA-CODE` 挑战值；`trackercdn` v1/v2 返回空 url。要打通需会员 `userid`+`token` 或补 SSA 签名。
- 官方档位：HQ 320k、SQ FLAC、Hi-Res（super/res 24bit 层）；车载 SQ/Hi-Res 仅超级 VIP。空间档（杜比全景声 / AI 音乐现场 Audio Vivid）是对象音频，壳内无渲染器不接；**酷狗流媒体不发 DSD，DSD 仅本地 .dsf/.dff**。
- 待验：蝰蛇全景声 3.0 官方说是算法生成 7.1.4，未用真实流验证（PND-AUDIO-039）；无会员账号。
- 默认档 `sq`；面板槽 `母带(super)/SQ(sq)`。

## 3. 账号/登录已知坑

- QQ 扫码登录缺 `p_skey` → 352/353 修；489 对齐 SPlayer-Next 的毫秒时间戳 + UUID。
- QQ 登录态与出口 IP 强相关：平板 104009 invalidq 不代表车机也失败；真车/换网复测为准。
- QQ 接口 `ct=24 / cv=0 / platform=20` 为网页口径；web 身份拿不到母带实体文件（Q001/Q000 purl 曾 CDN 404 是证据）。后来 489 附近已打通 Q001 真 5.1 取流（`QqApi` 70KB，含设备上下文 `QqDeviceContext`）。
- 平台与风控规则会变：历史结论保留为「当时实测」，新测要带日期与样本 hash。
- 合规：非官方客户端，不绕 DRM/会员权益，不传播曲库；Q001 等直链是账号权限下接口返回的临时地址。

## 4. 源内兜底与回落

- QQ：Q001 → F000 → M800 → M500 静默兜底；非会员优先免费曲并自动跳过试听曲（487）。
- 网易：`fallbackChain` 排除 `spatial` 档（壳内只能出 2ch）；`spatial` 档 UI 标注「壳内输出 2ch」。
- 切档预检：点选后预检新链接 → reload → toast；无资源则橙色回落条「已选 X 本曲无资源，实际播放 Y」；点当前实际档只提示不重载；QQ 失败默认不自动换网易云（489 设置开关）。
- 缓存：整曲缓存 + 预缓存（封面/歌词），按歌曲清理，LRU；转码缓存 600MB mtime 淘汰（历史）。

## 5. 后续待验（PND-AUDIO-038~041）

1. 网易 vivid/sky 真会员实取核验（要真实 SVIP 账号，看返回的声道/对象格式）。
2. 酷狗蝰蛇全景声 3.0 / 杜比实取。
3. QQ Q005 / 4.0 / 杜比 / DTS:X：恢复扫码后换 2–3 首歌抽检（预期仍无资源或下架）。
4. 自研引擎下 2ch SQ vs Q001 5.1 vs Q003 A/B 同响度盲听对比（最终是否多声道优于 2ch+引擎）。
