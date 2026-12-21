# 平板验收报告 · AURORA06 0.2.4（be525a1）

- 设备：小米平板 `0701205041A00540`（Android 17 / API 37，3200×2136 横屏，无 `com.huawei.hmsauto.audiocontrol`、无 `bus10_3da_out`）
- 依据：《平板测试卡_0.2.4.md》（先平板、后车机的上车前门禁）
- 执行日期：2026-12-21 12:2x ~ 13:2x（约 1 小时）
- 证据目录：`C:\Users\hjklu\carwork\_aurora_qa_024\evidence\`（约 200 个文件，下文按文件名引用）

## 0. 被测对象校验

| 字段 | 值 |
|---|---|
| APK 文件 | `AURORA06-0.2.4-be525a1.apk`（用户附件 `C:\Users\hjklu\Downloads\AURORA06-0.2.4-be525a1.apk`） |
| sha256 | `b56a71ca85ea6a80f4b241840e432c6205cd34bab139f96258c543d84f088200` |
| 字节数 | 14,287,918 B |
| 包名 / 版本 | `com.xiaota.aurora06` · versionName `0.2.4` / versionCode `6` |
| minSdk / targetSdk | 26 / 35 |
| 应用名 | 小塔音乐 |
| 签名 | `CN=Android Debug`，证书 SHA-256 `717ceba4d0205f132ddd758f74a05c87e4238fef219f5a311e6bbaabfd7a50e1`（与 973bb68 预检证书一致） |
| native 库 | 仅 4 个 `lib/androidx.graphics.path.so`（arm64/armv7/x86/x86_64），无 3DA/Avtr/audiosdk/ohos 原厂 native |
| 安装 | `adb uninstall com.xiaota.aurora06`（旧 0.1.0-ui-shell/1）→ `adb install` 0.2.4，MIUI 弹窗自动点 OK → `Success`，无解析包/签名错误 |
| 构建对应 | APK 内无 commit 串；`be525a1` 不在 GitHub origin（`git ls-remote` origin/main = `ceb0d58`）。`be525a1` 只能按构建记录/文件名对应，无法从仓库复核（同上一轮已记风险） |

**路由前提**：全程 `STEREO FALLBACK` / `2ch 降级`，降级原因恒为
`3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed`。
测试全过程中**从未**出现 `12CH · 48K · 3DA`。

---

## 1. 结果总表

| 用例 | 结论 | 摘要 | 主要证据 |
|---|---|---|---|
| TAB-01 安装/启动/2ch 降级 | **PASS** | 安装成功；顶栏胶囊 ≡ STEREO FALLBACK；左栏 2ch 降级 + 3DA 原因；前后台一致；logcat 34380 行 FATAL/ANR 0 | TAB-01_route-capsule.png · degradation-panel.png · after-bg-return.png · logcat.txt |
| TAB-02 七源播放 | **PASS** | 6 个在线源直出成功（各 2 首）；哔哩哔哩 64k 回落有提示；本地→TAB-05；千千音乐 2 次均 0.4~0.6s 内跨源兜底到网易云（诊断证实为游客 VIP_REQUIRED） | TAB-02_sources_matrix.txt + 24 张截图 |
| TAB-03 跨源兜底 + 2 秒保进度 | **PASS** | 兜底 0.2~0.6s 出「已换源」；暂停→seek 1/3→切源保进度：`切源保进度：千千音乐 → 网易云（59s）`，位置 00:59 保持后继续 01:04，±0s | TAB-03_cross-source_fallback.mp4 · fallback_click.mp4 · switched-source.png |
| TAB-04 错误细分 | **PASS（可触发项）** | 网易云 VIP_REQUIRED、QQ LOGIN_REQUIRED 104003、酷狗 VIP_REQUIRED fail_process=12、千千音乐 VIP_REQUIRED 全部在诊断原文出现并各自兜底成功；REGION_BLOCKED / RATE_LIMITED / CRISIS_BLOCKED(104009) / NO_STREAM 本轮未触发（NOT OBSERVED） | TAB-04_diagnostics.txt · diagnostics.png · diagnostics_2.png |
| TAB-05 content:// 本地 + 权限 | **PASS** | 5 首扫描成功、按专辑 2 组 / 按目录 2 组；两组各点 1 首 content:// 均出声（2116 / 2119）；拒权 toast 不扫描不崩；0.1.0 的 content:// 播不了问题未复现 | TAB-05_content-uri.txt + 9 张截图 |
| TAB-06 seek / 暂停 / ENDED 重播 | **FAIL（P0-6）** | seek/暂停/恢复/进度全部正常；**ENDED 不自动切下一首**：3 次复现（酷狗 03:48、本地 00:10、咪咕 03:59）均停在末尾 paused，等 8~25s 不动；ENDED 态按播放键=重播当前曲 0 起 | TAB-06_seek-resume.mp4 · TAB-06_ended-replay.png · TAB-06_local-ended.png · TAB-06_ended-replay-migu.png |
| TAB-07 切档回落 | **PASS** | 酷我：较高 192k→回落 标准 128k；极高 320k→回落 标准 128k；无损→回落 标准 128k；切回标准 正常。每次都有「音质回落：请求「X」，实际「标准 128k」」+「切档重载：X（保进度 Ns）」，位置不归零 | TAB-07_tier-fallback.png · tier-back-standard.png |
| TAB-08 歌单 | **PASS** | 收藏 1 首；最近播放 3 首（去重置顶）；自建 `QA 自建测试` 4 首（酷我/本地/酷狗/咪咕）；播放入队语义正确（队列 3→4 尾部追加）；强杀冷启动后全部保留 | TAB-08_favorites… · custom-playlist-4.png · queue-after-enqueue.png · reboot-retained.png |
| TAB-09 QQ 登录 | **BLOCKED** | 原生扫码弹窗正常出二维码，`ptqrshow` HTTP 200 → `ptqrlogin` 每 2s HTTP 200 errcode=66（等待扫码），**不是 104009**；WebView 兜底页可打开。无 QQ 账号可扫码 → 登录后行为、过期 LOGIN_REQUIRED 无法验证 | TAB-09_qq-login.png · qq-login-diag.png · qq-webview-fallback.png |
| TAB-10 RC-106 五页一致 | **FAIL（字段缺失）** | 资料库/音源/调音/设置 四页顶栏 ≡ STEREO FALLBACK；**播放页顶栏无路由胶囊**（仅左栏等价文案）；**diagnosticsJson 缺 `fallbackReason`**（其余 6 字段齐全）→ 命中「诊断缺关键字段」失败判据 | TAB-10_RC-106_page-1..5.png · TAB-10_RC-106_diagnostics.json |
| TAB-11 调音/守卫/自检 | **PASS（2 小项 N/A）** | 自检通过 + degraded=true + 原因指向 3DA；10 段 EQ + 超限演示守卫回缩 84 段（+12.0→+6.0）；UI 无声场 s1/s3/s5/s7 控件、无独立「守卫检查」按钮 → N/A；听感差异未耳测 | TAB-11_selftest.png · TAB-11_eq-guard.png |
| TAB-12 后台/前台 + 息屏亮屏 | **PASS** | Home 10s 回前台 02:08→02:36 继续；息屏 3s 亮屏 02:54 继续；无暂停事件、无白屏；胶囊与原因保持 | TAB-12_bg-foreground.mp4 · after-return.png · after-screen-on.png |
| TAB-99 六闸门 | **NO-GO** | P0-1/2/3/5 通过；P0-4 带缺陷（TAB-10）；**P0-6 FAIL**；TAB-09 BLOCKED | 见下 |

---

## 2. 逐条记录（步骤 / 通过标准 / 证据 / 失败判据）

### TAB-01 安装 / 启动 / 2ch 降级 — PASS
- 步骤：卸载旧包 → 装 0.2.4（sha256/字节数本地比对一致）→ 首次启动看顶栏胶囊与播放页左栏 → 回桌面再进。
- 结果：
  - 安装 `Success`，可正常打开；包名 `com.xiaota.aurora06`、0.2.4/6。
  - 顶栏胶囊 ≡ `STEREO FALLBACK`（`TAB-01_route-capsule.png`）。
  - 播放页左栏：`2ch 降级` · `degraded · STEREO FALLBACK` · `降级原因：3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed`（`TAB-01_degradation-panel.png`）。
  - Home → 回前台后胶囊与原因不变（`TAB-01_after-bg-return.png`）。
  - logcat 34380 行：`FATAL EXCEPTION` / `ANR` 命中 0，crash 缓冲为空（`TAB-01_logcat.txt`）；进程存活。
- 失败判据核对：无 `12CH · 48K · 3DA`；降级原因非空非泛化。

### TAB-02 七源播放 — PASS（附观察）
- 关键词 `海阔天空 BEYOND`，汇总：网易云 10 首 · QQ 音乐 10 首 · 酷狗 10 首 · 酷我 10 首 · 咪咕 64 首 · 哔哩哔哩 10 首 · 千千音乐 7 首（`TAB-02_search-7sources.png`）。
- 每源 2 首的档位/来源/是否换源见 `TAB-02_sources_matrix.txt`，要点：

| 源 | 曲目 1 / 曲目 2 | 生效档位 | 是否换源 |
|---|---|---|---|
| 网易云 | 海阔天空 03:59 →（下一首）海阔天空 03:59 | ① 酷狗 标准 128k ② 网易云 标准 128k | ① 已换源 ② 否 |
| QQ 音乐 | 1993劲歌金曲季选现场 03:24 → 03:59 | ① QQ 音乐 标准 128k ② 网易云 标准 128k | ① 否 ② 已换源 |
| 酷狗 | 1993马来西亚Unplugged 04:14 → 怀念经典金曲 03:48 | 酷狗 标准 128k ×2 | 否 |
| 酷我 | Amani 1993 马来西亚演唱会 04:03 → 喜欢你 m 28s 00:28 | 酷我 标准 128k ×2 | 否 |
| 咪咕 | 华纳廿三周年 05:24 → 大马版 06:15 | 咪咕 标准 128k ×2 | 否 |
| 哔哩哔哩 | 贝斯cover 04:21 → 蒸汽波 Citypop 04:39 | 哔哩哔哩 标准 64k ×2（提示：音质回落：请求「标准 128k」，实际「标准 64k」） | 否 |
| 千千音乐 | 海阔天空（女版）02:49 →（现场版）03:07 | 网易云 标准 128k ×2 | 是（已换源） |
| 本地 | 见 TAB-05（晨光 2116 / 微风 2119） | 本地文件 | — |

- 观察 OBS-02：千千音乐作为主源两次都未直出；诊断原文 `千千音乐 直链失败: VIP_REQUIRED: 千千音乐该曲为 VIP 曲目（游客只能试听/无直链）` → 属游客态正常兜底，不算 bug，但界面上点了「千千音乐」的曲目实际播的是网易云。
- 观察 OBS-04：测试卡列的七源含「本地」不含「千千音乐」；App 实际在线源为 7 个（含千千音乐），本地在「本地音乐」tab 单列。

### TAB-03 跨源兜底与 2 秒保进度 — PASS
- 兜底时效（UI note 毫秒数即兜底源耗时）：
  - 网易云 #1 → `已换源 · 酷狗 标准 128k`，note `千千音乐 兜底失败: 兜底搜索无匹配(候选6首) (206ms)`
  - QQ 下一首 → `已换源 · 网易云 标准 128k`，note `(245ms)`
  - 千千音乐 → `已换源 · 网易云 标准 128k`，note `(418ms)` / `(574ms)` / `(628ms)`
  - 诊断里各兜底源耗时：酷我 394~574ms、咪咕 1057~1363ms、酷狗 (415ms 级)。全部远小于 2 秒预算；无一次卡「解析中…」或静默无声。
- 切源保进度（录屏 `TAB-03_cross-source_fallback.mp4`，40s 级）：
  1. 播放「海阔天空（现场版）· 环尼宝贝练习生」= 千千音乐 → 已换源 网易云（59s 档位 标准 128k）。
  2. 暂停（01:04）→ 进度条 seek 到 1/3 → `00:59 / 03:07`。
  3. 点「切源保进度」→ note：`切源保进度：千千音乐 → 网易云（59s） · 主源 网易云 命中 standard`；时间仍 `00:59`（±0s）。
  4. 按播放 → 从 00:59 继续（4s 后 01:04，dumpsys audio `started piid:9327`）。
- 另一段录屏 `TAB-03_fallback_click.mp4`：资料库点千千音乐行 → 约 0.5s 内出现「已换源 网易云 标准 128k」（`TAB-03_fallback-click-result.png`）。

### TAB-04 VIP_REQUIRED / LOGIN_REQUIRED / 全源错误细分 — PASS（可触发项）
- 设置页 → 点「诊断」→ 音源诊断输出原文（`TAB-04_diagnostics.txt`，从 UI XML 抽取，3,043 字）：
  - 网易云：`直链失败: VIP_REQUIRED: 网易云没有可用的非试听播放地址（可扫码登录会员账号或换源）` → 跨源兜底 酷狗 `usedFallback=true quality=标准 128k trial=false`
  - QQ 音乐：`直链失败: LOGIN_REQUIRED: 该曲需要登录会员/购买权益（104003），可换源` → 兜底 酷狗
  - 酷狗：`直链失败: VIP_REQUIRED: 酷狗免登只返回 VIP/版权受限曲（fail_process=12/空直链）；需登录或换源` → 兜底 酷我
  - 千千音乐：`直链失败: VIP_REQUIRED: 千千音乐该曲为 VIP 曲目（游客只能试听/无直链）` → 兜底 网易云
  - 酷我 / 咪咕 / 哔哩哔哩：`直链成功: quality=标准 128k(64k) trial=false bitrate=… len=…` + http=206 细节
  - 每源带耗时：网易云 2023ms、QQ 2381ms、酷狗 1896ms、酷我 936ms、咪咕 1897ms、哔哩哔哩 1027ms、千千音乐 1385ms。
- 未观测（NOT OBSERVED，既不计 PASS 也不判 FAIL）：`REGION_BLOCKED`、`RATE_LIMITED`、`CRISIS_BLOCKED / 104009 invalidq`、`NO_STREAM` —— 本网络/游客态下未构造出来。
- 敏感信息：UI/诊断文本无 Cookie/token（扫码诊断里仅 `cookies=[qrsig=***]` 掩码，`TAB-09_qq-login-diag.png`）。
- 限制：应用层无 `android.util.Log`，logcat 无业务日志；错误主要靠 UI 与诊断文本取证（与上一轮同）。

### TAB-05 content:// 本地播放 + 权限 — PASS
- 文件（`/sdcard/Music`）：`01_晨光测试曲`(id 2116, QA测试专辑)、`02_夜色测试曲`(2117)、`04_晚霞测试曲`(2325，本轮新增)、`03_微风测试曲`(2119, QA单曲专辑)、`05_星辰测试曲`(2326，本轮新增)，共 5 首。04/05 由 01/03 复制后 mutagen 写入各自 TIT2 再推回重扫。
- 权限：新装 granted=false → 本地音乐 tab「扫描本地音乐」→ 系统弹窗「允许“小塔音乐”访问设备上的音乐和音频？」→ 点「始终允许」→ `READ_MEDIA_AUDIO granted=true` → toast「本地音乐扫描完成：5 首」，徽标 `本地音乐（5）`，摘要 `共 5 首 · 按专辑 2 组 · 按目录 2 组 · 点曲目即从所在组起播`（`TAB-05_local-scan.png`）。
- 分组：按专辑 `QA测试专辑（3）` / `QA单曲专辑（2）`；按目录 `Music/QA_Album（3）` / `Music/QA_Singles（2）`（`TAB-05_local-dir-group.png`）。
- 播放（实际 URI 取自 `shared_prefs/aurora_library.xml`，DEBUGGABLE 包 run-as 可读）：
  - 按专辑点「晨光测试曲」→ 来源胶囊 `本地` + 档位 `本地文件` + note `本地文件直出` → URI `content://media/external/audio/media/2116`；dumpsys audio `12:55:20.990 piid:9343 started`；`TAB-05_local-album-play.png`
  - 按目录点「微风测试曲」→ 同格式；URI `content://media/external/audio/media/2119`；`12:56:23.306 piid:9351 started`；`TAB-05_local-dir-play.png`
  - `aurora_library.xml` 中 LOCAL 条目 extra：`local.dir=Music/QA_Album`、`local.size=161075`（=源文件字节数）、`durationMs=10031`（=MediaStore duration）
- 拒权：`pm clear` → 重进 → 本地音乐 → 扫描 → 弹窗点「拒绝」→ 提示 `未授予音频读取权限：无法扫描本地音乐（可在系统设置里开启）`，不扫描（仍无计数/无列表），pid 29299 存活不崩（`TAB-05_denied-permission.png`）；再点扫描选「始终允许」→ 恢复 5 首（`TAB-05_local-scan-after-regrant.png`）。
- 0.1.0 曾出现 `content://` 播放失败（MalformedURLException: unknown protocol: content）—— 本版 0.2.4 未复现。

### TAB-06 seek / 暂停 / ENDED 重播 — **FAIL（P0-6）**
- 通过的项（曲目：海阔天空·酷狗 03:48，已换源；录屏 `TAB-06_seek-resume.mp4`）：
  - seek 到 1/3 → `01:14`（理论 01:16）✓
  - 暂停 5 秒：`01:15` 保持不动 ✓；恢复 → `01:19` ✓
  - seek 到 2/3 → `02:32`（理论 02:32）✓
  - seek 到临近末尾 → `03:45` ✓；进度条时间实时刷新 ✓
- **失败的项：ENDED 不自动切下一首（三次复现）**
  1. 酷狗 03:48（搜索全量队列 121，下一首明确存在）：到 `03:48 / 03:48` 后停在暂停态（▶），轮询 10s+ 不变，无报错、无下一首（`TAB-06_ended-replay.png`；dumpsys audio `12:58:48.973 paused`，其后 `underrun`）。
  2. 本地 晨光测试曲 00:10（队列 3：晨光→晚霞→夜色）：`13:00:10.690 started` → `13:00:20.834 paused`（10.1s 播满）；8s 后仍停 `晨光测试曲 00:09~00:10 / 00:10`（`TAB-06_local-ended.png`）。
  3. 咪咕 海阔天空 03:59（队列 4 尾部）：`13:12:56.216 paused`，停在 `03:59 / 03:59`（`TAB-06_ended-replay-migu.png`）。
- ENDED 态按播放键：重播当前曲从 0 起（00:03，`12:59:45.827 started`）—— 0.1.0 的「ENDED 按播放没反应」已修，但也不是切下一首。
- 结论：命中失败判据「ENDED 卡在末尾或重复当前曲」→ **FAIL**，且正是 0.2.2 修复范围（P0-6）的回归。

### TAB-07 切档回落（RC-502）— PASS
- 曲目：酷我 Amani（1993马来西亚演唱会）04:03，初始 标准 128k。
- 切档序列（每步等 2.5s 读 UI）：

| 点击档位 | note 原文 | 位置 |
|---|---|---|
| 较高 192k | `音质回落：请求「较高 192k」，实际「标准 128k」` + `切档重载：较高 192k（保进度 13s） · 主源 酷我 命中 标准 128k` | 00:16（不回 0） |
| 极高 320k | `音质回落：请求「极高 320k」，实际「标准 128k」` + `切档重载：极高 320k（保进度 56s）` | 00:58 |
| 无损 | `音质回落：请求「无损」，实际「标准 128k」` + `切档重载：无损（保进度 68s）` | 继续 |
| 标准 | `切档重载：标准 128k（保进度 85s） · 主源 酷我 命中 标准 128k` | 01:28（85s ✓） |

- 来源胶囊与音质标签始终跟随实际档位（标准 128k）；不崩、不静默。
- 观察 OBS-05：出现「音质回落」提示行后，整排档位按钮上移约 54px（点击区从 y1583–1691 → y1529–1623），属布局跳动，手点/自动化都需注意（本轮首次点极高/无损因此点空，重测后命中）。
- 哔哩哔哩 64k 回落同样有显式提示（见 TAB-02）。

### TAB-08 歌单：收藏 / 最近 / 自建 / 重启保留 / 入队 — PASS
1. 收藏：播放页点「加入收藏」→ toast `已收藏：Amani (1993马来西亚演唱会)`（`TAB-08_favorite-added.png`）→ 我的歌单 收藏 1 首，列表含该条（`TAB-08_my-playlists.png`）。
2. 最近播放 3 首（实际起播自动记录 · 去重置顶 · 最多 100 首）：`01 Amani 酷我 04:03 / 02 晨光测试曲 本地 00:10 / 03 海阔天空 酷狗 03:48`，最新在前（`TAB-08_recent.png`）。
3. 新建 `QA 自建测试`（`TAB-08_custom-playlist-created.png`）→ 加 3 源各 1 首：酷我 Amani、本地 晨光、酷狗 海阔天空 → 3 首（`TAB-08_custom-playlist.png`）；后又加 咪咕 海阔天空 → 4 首（`TAB-08_custom-playlist-4.png`）。
4. 队列语义：
   - 行 1「播放」→ 队列 = 歌单 3 首 `[Amani, 晨光, 海阔天空]`（即「清空队列后播放」语义）。
   - 行 4「入队」：队列 3 → 4，尾部追加咪咕海阔天空（`TAB-08_queue-after-enqueue.png`）；播放入口点第 4 条 → `咪咕 主源 咪咕 命中 标准 128k` 00:06 / 03:59，队列 4。
   - 观察 OBS-06：队列里已有同曲（同源同 ID 的酷狗海阔天空）时再点「入队」，toast 仍显示 `已加入队列：1 首`，但队列计数保持 3（去重）—— 提示与实际不一致，建议去重时改文案或直接忽略。
5. 强杀 `am force-stop` → 冷启动（新 pid 420）→ 收藏 1 / 最近 3 / `QA 自建测试` 4 条（酷我/本地/酷狗/咪咕）全部保留、条目完整（`TAB-08_reboot-retained.png`）。

### TAB-09 QQ 登录 — BLOCKED
- 入口存在：设置 → 音源账号 → QQ 音乐「扫码登录」。
- 原生扫码：弹窗正常显示二维码，`等待扫码（用手机 QQ 扫一扫，每 2 秒自动查询）`（`TAB-09_qq-login.png`）；展开诊断原文（`ui_t09_dlg2.xml`）：
  - `13:09:23 [qr-show] GET xui.ptlogin2.qq.com/ssl/ptqrshow → HTTP 200 363ms cookies=[qrsig=***]`
  - `13:09:26 … [qr-poll] GET xui.ptlogin2.qq.com/ssl/ptqrlogin → HTTP 200 errcode=66 82ms …`（持续每 2 秒，errcode=66=等待扫码）
  - **未出现 104009 invalidq**。
- 网页扫码（WebView 兜底）：弹窗打开 QQ「快捷登录」页（`使用QQ手机版扫码登录`、`二维码失效 请点击刷新`、密码登录/注册账号/意见反馈）→ 与上一轮表现一致（`TAB-09_qq-webview-fallback.png`）。
- BLOCKED 原因：自动化环境无 QQ 账号可扫码/确认，也无 Cookie 可贴 → 「登录成功后行为」「登录态过期 LOGIN_REQUIRED 显式」两项无法验证。
- 复测条件：人工用手机 QQ 扫一次码（或给一份有效 Cookie）→ 重跑 TAB-02 QQ 曲目与 TAB-04 的 LOGIN_REQUIRED。

### TAB-10 RC-106 路由胶囊 / UI 状态一致性 — **FAIL（字段缺失）**
- 五页顶栏（`TAB-10_RC-106_page-1..5.png`）：
  - 页 1 播放页：**顶栏没有路由胶囊**（顶栏只有 歌词|队列 与 驻车/行车 控件）；等价降级文案在左栏 `degraded · STEREO FALLBACK` + `2ch 降级` + 原因。
  - 页 2 资料库 / 页 3 音源 / 页 4 调音 / 页 5 设置：顶栏胶囊均为 `STEREO FALLBACK`，无 `12CH · 48K · 3DA`、无绿灯成功态。
- 设置页 `引擎诊断（diagnosticsJson）` 原文（`TAB-10_RC-106_diagnostics.json`）：
  `{"apiVersion":3,"route":"STEREO_2CH","routingMode":"AUTO","engineMode":"HYBRID","sampleRate":48000,"packetsWritten":0,"underruns":0,"shortWrites":0,"lufs":-120.0,"truePeakDb":-120.0,"factorySdkAvailable":false,"activePresetId":"flat","lastError":null}`
  - 有：route ✓ packetsWritten ✓ underruns ✓ shortWrites ✓ lufs ✓ truePeak ✓
  - **缺：fallbackReason ✗**（降级原因只在 JSON 上方文字行 `降级原因：3DA output unavailable…` 与自检行）
- 无敏感信息（JSON 与文字行无 cookie/token）。
- 判定：命中失败判据「诊断缺关键字段」→ FAIL。修复只需在 diagnosticsJson 补 `fallbackReason`（与 UI 同源字符串）；播放页顶栏是否补胶囊由 UI 线按 RC-106 口径定（若认可左栏等价文案则不需改）。

### TAB-11 调音 UI / 守卫 / 自检 — PASS（2 小项 N/A）
- 自检（引擎自检按钮）：`自检：通过 · degraded · route=STEREO_2CH: 2ch PCM16 output is ready; 2ch (including 3DA fallback) is a legal route, 3DA 150-packet selfTest is not applicable · 降级：3DA output unavailable: …` → passed=true、degraded=true、degradedReason 指向 3DA（`TAB-11_selftest.png`）。
- EQ/守卫：点「超限演示」→ `守卫回缩 84 段 | 超限演示 · 峰值 +6.4 · 模态 +2.3 · 侧段 +0.0 dB · 原始命中：ch0:peak=12.97dB>8.0；ch1:peak=12.97dB>8.0 · 回缩示例：ch00 60 +12.0→+6.0`；点「直通」→ `守卫通过 | 直通 · 峰值 +0.0 …`、`10 段 EQ · cabin10（0/10 非零）`（`TAB-11_eq-guard.png`）。
- N/A：UI 没有「声场 s1/s3/s5/s7」控件，也没有独立「守卫检查」按钮（守卫在「应用到引擎」/选预设时自动计算）→ 两项记 N/A。
- 观察 OBS-07：重启后设置页引擎行显示 `API v3 · 直通 · 未自检 · degraded`（自检结果不持久）；需再点一次自检。
- 未验证：EQ 调节后的听感差异（自动化无法耳测）。

### TAB-12 后台 / 前台 + 息屏亮屏 — PASS
- 播放中（咪咕 海阔天空 03:59）Home → 10s → 回前台：02:08 → 02:36 继续播放；胶囊 `STEREO FALLBACK`、`2ch 降级`、降级原因不变；无白屏（`TAB-12_after-return.png`、`TAB-12_home-background.png`、录屏 `TAB-12_bg-foreground.mp4`）。
- 息屏（keyevent 26 → `mWakefulness=Asleep`）3s → 亮屏（`Awake`）→ 解锁：02:54 继续播放；dumpsys audio 无 pause 事件；胶囊保持（`TAB-12_after-screen-on.png`）。
- logcat 全程 0 FATAL/ANR；pid 420 存活。

---

## 3. TAB-99 六道闸门汇总（0.2.4 平板波）

| 闸门 | 结果 | 依据 |
|---|---|---|
| P0-1 2ch 有声 | ✅ PASS | TAB-01/02：6 个在线源直出 + 本地 2 首 + 多次跨源兜底，dumpsys audio 均有 `started` |
| P0-2 降级不崩 | ✅ PASS | logcat FATAL/ANR 0；pm clear/force-stop/息屏多轮后进程存活 |
| P0-3 降级原因展示正确 | ✅ PASS | `3DA output unavailable: …bus10_3da_out…` 出现在播放页左栏、设置页、自检、调音 chip 说明 |
| P0-4 RC-106 五页胶囊一致 | ⚠️ 带缺陷（记 FAIL 项） | 四页顶栏 ≡ STEREO FALLBACK；播放页顶栏无胶囊（左栏等价文案）；**diagnosticsJson 缺 fallbackReason** |
| P0-5 歌单重启保留 | ✅ PASS | TAB-08：强杀冷启后 收藏 1 / 最近 3 / QA 自建测试 4 全在 |
| P0-6 ENDED 重播 | ❌ **FAIL** | TAB-06：3 次复现 ENDED 停在末尾 paused，不自动切下一首 |

### 放行结论：**平板波 NO-GO —— 0.2.4 不放行上车**

- 阻塞项 1（P0）：**TAB-06 / P0-6 ENDED 不自动切下一首**（在线酷狗 03:48、本地 00:10、咪咕 03:59 三处复现；ENDED 后 dumpsys audio 只有 `paused`，无下一次 `started`）。
- 阻塞项 2（P0 字段）：**TAB-10 diagnosticsJson 缺 `fallbackReason`**。
- 未通过项：TAB-09 BLOCKED（无 QQ 凭据；不计 PASS，但当前出口未见 104009，原生扫码链路 HTTP 200/errcode=66 正常）。
- 其余 9 条（TAB-01/02/03/04/05/07/08/11/12）通过；0.1.0 遗留的 content:// 本地播放失败在本版已修复。

---

## 4. 修复建议与原因分析（基于 0.1.0/973bb68 既往经验）

1. **ENDED 自动切下一首（P0-6，必修）**
   - 现象：播完 → dumpsys audio 记 `paused` 而非 idle；UI 停在 `总时长/总时长` 且按钮回 ▶；按播放变重播当前曲。0.2.2 的修复在 0.2.4 上对「在线流 / 本地 / 队列尾」三类都不生效。
   - 可能原因（按 0.1.0 的 `AuroraPlayer` 结构推断）：`onPlaybackStateChanged(STATE_ENDED)` 里没有调 `seekToNextMediaItem()/play()`；或 `togglePlayPause()` 的 ENDED 分支（重播当前曲）先把 `playWhenReady` 置回并在 `STATE_ENDED` 不触发 advance；也可能 0.2.4 新加的队列逻辑（搜索 121 全量、歌单清空队列）把 `setMediaItems` 重置了 repeat/advance 设置。
   - 建议：在 `STATE_ENDED` 回调里显式判断 `hasNextMediaItem()` → `seekToNextMediaItem(); prepare(); play()`，队列尾按产品口径停住或循环；「ENDED 点播放=重播当前曲」保留在 `togglePlayPause` 里，二者分开处理，不要互相覆盖。修完回归：在线 3:48、本地 10s、队列尾、搜索队列中段四场景各跑一遍（可全部脚本化：seek 到末尾-3s 等 8s 看标题是否变）。
2. **diagnosticsJson 补 `fallbackReason`**：直接把设置页那条 `降级原因：…` 的字符串放进 JSON（`fallbackReason: "3DA output unavailable: …"`）；`apiVersion` 可保持 3 加字段。顺便让 `packetsWritten` 在有播放时非 0（本轮全程 0，因为降级路 2ch 不经过 3DA 计数——若产品定义如此则不用改，建议在文档注明）。
3. **播放页顶栏胶囊**：RC-106 口径写明「五页顶栏一致」，当前播放页把顶栏让位给了歌词/队列/驻车控件。二选一：补一枚顶栏胶囊；或在测试卡/设计文档明确「播放页以左栏降级区为等价文案」。
4. **千千音乐游客态**：搜索列表里千千音乐整段都是 VIP 曲（游客只能试听/无直链），用户点了之后看到的是「已换源 · 网易云」。建议列表层给「游客仅试听」标或把千千音乐排在后面，减少「点 A 播 B」的困惑。
5. **布局/文案小问题**：`音质回落` 提示行出现后档位按钮整行上移 54px（跳动）；队列去重时 toast 仍写「已加入队列：1 首」。
6. **验证加速**：应用是 DEBUGGABLE 且持久化在 `shared_prefs/aurora_library.xml`、`aurora_source_kit.xml`，用 `run-as com.xiaota.aurora06 cat shared_prefs/aurora_library.xml` 可直接读最近/收藏/歌单/本地 content URI，比翻 UI 快且可留档（注意 `aurora_source_kit.xml` 里有网易云 NMTID cookie，勿外传）。
7. 下一版出包若仍需逐项回归，建议：ENDED（P0-6）、fallbackReason、播放页胶囊三项做成了自动断言（seek 到末尾等 8s、读设置页 XML JSON 字段、读顶栏文本），其余复用本轮脚本 `C:\Users\hjklu\carwork\_aurora_qa_024\*.ps1`。

---

## 5. 证据索引（`C:\Users\hjklu\carwork\_aurora_qa_024\evidence\`）

- 文本：`TAB-02_sources_matrix.txt`、`TAB-04_diagnostics.txt`、`TAB-05_content-uri.txt`、`TAB-05_aurora_library_prefs.xml`、`TAB-10_RC-106_diagnostics.json`、`TAB-01_logcat.txt`、`ui_t*.xml`（每步 UI 快照）
- 录屏：`TAB-03_cross-source_fallback.mp4`、`TAB-03_fallback_click.mp4`、`TAB-06_seek-resume.mp4`、`TAB-12_bg-foreground.mp4`
- 截图：`TAB-01_*`（3）、`TAB-02_*`（24）、`TAB-03_*`（2）、`TAB-04_*`（2）、`TAB-05_*`（9）、`TAB-06_*`（3）、`TAB-07_*`（2）、`TAB-08_*`（15）、`TAB-09_*`（4）、`TAB-10_*`（5）、`TAB-11_*`（2）、`TAB-12_*`（3）
- 缩略图（Read 用）：`evidence\view\*.jpg`