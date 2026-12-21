# DB 建议 · 0.2.1 实车准入 · 2026-12-21

> 只写建议，不改历史库；是否入库由知识库负责人拍板。命名按既有 `PND-AUDIO-NNN` 顺延，如已被占用请重新编号。

| 建议编号 | 标题 | 事实（可复核） | 建议写入内容（摘要） | 证据 |
|---|---|---|---|---|
| PND-AUDIO-063 | 3DA AudioTrack 冷启后 `-1003` Buffer Timeout 被摘轨 | 冷启 `Avtr3DA AudioTrack built … enc=1001 sr=48000 ch=12 dev=29:bus10_3da_out` 后 ~1.8–3 s `onAudioException exceptionId -1003` + `errorCallbackFromNative -2103445641/-73/-33` + `AudioTrack_Buffer_Timeout` → `AT::remove`（session 2185/2201/2217/2577）；3 冷启 + pm clear + 3 自检全部复现；播放重建后 piid 2207 started、underruns 0 | 现象、日志指纹、复现步骤、影响（冷启首测自检未通过）、处置（自检/播放前重建轨道，或首帧预填/首 callback 超时加大） | ISSUE-01；`logs/RC-005_coldstart1_audio_exc.txt`、`logs/RC-201_selftest_r6_logcat.txt` |
| PND-AUDIO-064 | 播放页缺路由胶囊（五页一致 4/5） | 资料库/音源/调音/设置 4 页含「12CH · 48K · 3DA」；播放页仅 歌词/队列 75/驻车/行车/关 | 期望五页均显示同一胶囊；播放页补上或写明刻意不显示 | ISSUE-05；`screenshots/crop_play_top.png`、`snippets/RC-106_play.ui.xml` |
| PND-AUDIO-065 | 0.2.1 原厂 SDK 探测为不可用 + 16ch 引擎未合入 | dex 中 huawei/audiocontrol/EqualizerManager 命中 0；`factorySdkAvailable=false`；UI「原厂 SDK：不可用（平板/无 HMS 车控）」；16ch 摘要「只读占位」「驻车可编辑（待合入）」；而真实车机 audioprobe2 可读写原厂 117 项 | 记录该包能力范围与「不可用」文案误导性（车机并非平板）；作为 RC-40x/30x 未测的依据 | ISSUE-03；`oem/initial_snapshot.json`、`snippets/ui_tuning.xml` |
| PND-AUDIO-066 | 0.2.1 引擎自检 CAP-150 实车 3/3 通过 | 「引擎自检」UI 结果 `12ch 3DA16 output ready (ENC=1001, 48000, 12ch, packet=44472B)`；每次 Skipped 183–186 frames ≈3.05–3.1 s；首次冷启首测「未通过」 | 记为正例基线（150 包×44472B≈3.0 s 吻合）；同时记首测失败条件 | `logs/RC-201_selftest_r6_logcat.txt`、`logs/RC-201_selftest_run2.logcat.txt`、`logs/RC-201_selftest_run3.logcat.txt` |
| PND-AUDIO-067（可见） | 车机环境有两处自复活噪声 | `com.avatr.ivi.pet` 每 5 s 播 `piid:991`；`com.avatar06.overlay` force-stop 后自动复活并抢 `mFocusedApp` | 测试前先 `dumpsys window | grep mFocusedApp`；被抢时先 force-stop overlay 再 `am start` 被测包 | ISSUE-06；`logs/RC-002_check1.txt` |
| PND-AUDIO-068（可见） | 本机无 `screenrecord`，/proc/asound 不可读 | `/system/bin` 无 screenrecord；`/proc/asound/cards` Permission denied | 录屏改用 screencap 序列 + uiautomator dump；声学回采必须外接声卡/校准麦 | `logs/RC-004_checks.txt` |
