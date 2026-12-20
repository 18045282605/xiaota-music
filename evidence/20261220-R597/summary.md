# Summary · 20261220-R597（内置麦 P0 #2 / P0 #2b）

**一句话：`surround` 状态决定用户 9 段 EQ 是否进入后级——仅 `surround=1` 生效；`surround=2/3/5/7` 全部屏蔽，且旧 `EqualizerManager` 与 `AudioControlManagerBasic` 两条写入路径在声学上等效。**

## 1. 判定

| 项 | 结果 | 范围 / 证据强度 | DB |
|---|---|---|---|
| P0 #2 双路径 EQ A/B | **PASS** | 相对 20–8000 Hz，内置麦，单次 trial | `MEA-20261220-06` / `CON-AUDIO-022` |
| P0 #2b 五态指纹 + 逐态 EQ 门控 | **PASS** | 相对 20–8000 Hz，内置麦，每态单次 | `MEA-20261220-07` / `CON-AUDIO-023` |
| 12-19 P0 #2 手机/校准麦历史数据 | **INCONCLUSIVE** | s2 门控已解释 +0.18 dB，不再作为 EQ 生效证据；保留为历史基线 | `MEA-20261219-01` / `CON-AUDIO-005`（已推翻） |
| 12 路 U7Pro 基线 / provisional 延时 | **INCONCLUSIVE** | 单次、ch4 仅 1 次有效、LFE 复测不一致；仅作解析器测试输入 | `MEA-20261219-02` / `PND-AUDIO-031` |
| P0 #1 12 路短音定位 | **BLOCKED** | 需人在车内听音填 `tones_sheet.csv` | `PND-AUDIO-004` |
| 校准麦重复性 / >10 kHz | **BLOCKED / 未测** | 内置麦未校准、单次；>10 kHz 有异常跳变 | `PND-AUDIO-005` / `PND-AUDIO-023` |

## 2. P0 #2 · 双路径 EQ A/B（13:00–13:06，20–8 kHz）

写入值 `[bass0=3,其余0]`；差值表（均值 / 最大绝对差）：

| 比较 | mean dB | max dB | 关键频点（dB） | 判定 |
|---|---:|---:|---|---|
| s2: old3 − orig | −0.02 | 0.23 | 20–8k 全部 ≤0.23 | 无响应 |
| s2: basic3 − old3 | 0.00 | 0.18 | 20–8k ≤0.18 | 无响应 |
| s1: orig − s2 orig | −1.47 | 3.64 | 20 −1.41、40 −1.79、100 −3.19、8k −1.98 | 切 s1 后原厂 EQ 被激活 |
| s1: old3 − s1 orig | +1.85 | 3.86 | 20 +3.86、40 +3.65、100 +3.08、200 +2.89、400 +1.13、500 +0.72、1k −0.06、4k +1.05、8k +1.55 | 生效 |
| s1: basic3 − s1 orig | +1.87 | 3.82 | 与 old3 逐带一致 | 生效 |
| s1: basic3 − old3 | **+0.02** | **0.12** | 全带噪声内 | 双路径声学等效 |

结论：
- `surround=2` 下两套 SDK 写入都 `ret=true`、快照读回 `bass0=3`，但无声学响应 → **surround 门控**，不是「旧路径是 UI 镜像」。
- 切到 `surround=1` 后旧路径与 basic 路径等值等效；旧路径写入不切 surround 也立即出现 +3.86 dB@20 Hz 台阶。
- `full2` G2 的 ±3 dB 1:1 只可能在 s1 下测得，原文标注「G2 surround=2」应修正；G0 <0.16 dB 是 s2 屏蔽。
- 高频 >10 kHz 不可信：`p02_basic3_s1` 在 10–20 kHz 有 +5~+6 dB 异常跳变，`p02_old3` 在 16–20 kHz 有 −1.4~−2.3 dB 漂移；结论限于 20–8000 Hz。
- 13:06:08 已恢复原厂并 `snapshot` 复核。

## 3. P0 #2b · 五态 surround 指纹（flat EQ，相对 s2_flat，20–8 kHz）

| 频点 Hz | s1 | s3 | s5 | s7 |
|---|---:|---:|---:|---:|
| 20 | −0.57 | +0.84 | +2.46 | +0.35 |
| 40 | −0.54 | +0.87 | +2.51 | +0.36 |
| 63 | −0.57 | +0.89 | +3.23 | +0.33 |
| 100 | −0.47 | +0.84 | +3.02 | +0.42 |
| 400 | +1.25 | +2.57 | +0.47 | +1.58 |
| 500 | +1.10 | +2.31 | +0.42 | +1.39 |
| 1k | −0.22 | −0.50 | −0.15 | −0.29 |
| 4k | +0.28 | +0.01 | +4.89 | −0.59 |
| 8k | −0.30 | −0.78 | +0.41 | −1.23 |
| 20–8k mean / max | −0.16 / 1.25 | +0.39 / 2.57 | +1.38 / 4.89 | −0.03 / 1.58 |

补充：s5 在 80 Hz +4.04 dB；s7 8k −1.23 dB；完整 31 带见 `measurement/p0_2b_5modes_analysis.json`。方向与 `full2 G1`（s1/s3/s5/s7 相对 s2 染色）一致，幅度因内置麦未校准而不同。

## 4. P0 #2b · 逐态 EQ 门控（写 `[bass0=3,其余0]`，相对各自 flat）

| 状态 | basic 路径 mean / max (dB) | 旧路径 mean / max (dB) | logcat / 读回 | 结论 |
|---|---:|---:|---|---|
| s1 | +0.59 / **3.03**（20 +3.03、31.5 +2.67、40 +2.49、63 +1.42、100 +0.37） | 未另测（前轮已验证等效） | `ret=true`、读回 bass0=3 | **激活** |
| s2 | −0.01 / 0.16 | 未另测（前轮 0.23/0.18） | `ret=true`、读回 3 | 屏蔽 |
| s3 | 0.00 / 0.08 | −0.02 / 0.13 | `ret=true`、读回 3、surround 保持 3 | 屏蔽 |
| s5 | +0.02 / 0.07 | −0.04 / 0.15 | `ret=true`、读回 3、surround 保持 5 | 屏蔽 |
| s7 | −0.01 / 0.14 | −0.03 / 0.16 | `ret=true`、读回 3、surround 保持 7 | 屏蔽 |

13:16:04 / 13:18:10 最终快照均为原厂：`eqMode=CUSTOMIZE eqPara=[bass0=1,superbass=-1,bass=-1,bassmid=1,mid=1,midtre=1,treble=0,supertreble=0,treble0=0] surround=2 loudness=1 volAdaptive=0 headrest=0 spatialEffect=1 soundSim=10 specField=3 sweetSpot=0 ssAdaptive=1 smartVol=1 mediaFeature=1`。

## 5. 证据摘录（≤20 行）

```text
# measurement/logs/logcat_eq_gate_s3s5s7.txt（节选，完整文件入库）
12-20 13:15:44.268 I/AUDIOSDK: [CTL] BEGIN op=seteqbasic val=-999 vals=3,0,0,0,0,0,0,0,0 mode=null
12-20 13:15:44.285 I/AUDIOSDK: [CTL] SNAP[before] eqMode=CUSTOMIZE eqPara=Equalizer{bass=-1; bass0=1; ...}
12-20 13:15:44.299 I/AUDIOSDK: [CTL] SNAP[before] surround=3 loudness=1 volAdaptive=0 ... specField=3 ...
12-20 13:15:44.305 I/AUDIOSDK: [CTL] EQ_BASIC_WRITE BASS0(0)=3 ret=true
12-20 13:15:44.429 I/AUDIOSDK: [CTL] EQ_BASIC_WRITE SUPERBASS(1)=0 ret=true
...（其余 7 段均 ret=true）
```

- 完整日志：`measurement/logs/logcat_eq_gate_s3s5s7.txt`、`logcat_oldpath_s3s5s7.txt`、`logcat_oldpath_s5_recheck.txt`、`logcat_audiosdk_roundtrip.txt`、`logcat_audiosdk_p0_2b.txt`。
- 原始分析：`measurement/p0_2_builtinmic_analysis.json`、`measurement/p0_2b_5modes_analysis.json`。
- 原始 PCM / 完整包：外部归档 `20261220-R597_raw.zip`（sha256 `c95cebb0…`，见 `README.md`）。

## 6. 工程影响与未闭环

- HYBRID 引擎默认固定 `surround=2` 时，用户 9 段 EQ 与 s1/s3/s5/s7 的声场染色都被绕开；启动读回并固定 s2 即可，9 段写平为冗余保险。
- 若选 `surround=1`（唯一激活用户 EQ 的模式），必须显式写平 9 段并读回；两条 SDK 路径都能写，建议统一走 `AudioControlManagerBasic`。s3/s5/s7 同样屏蔽用户 EQ，但带各自声场染色（s5 低频/4k 抬升明显）。
- 未闭环：① 每态 2–3 次重复 + U7Pro 校准麦 + 同位置复核（`PND-AUDIO-005`）；② >10 kHz 外部麦测量（`PND-AUDIO-023`）；③ P0 #1 短音定位人工听音（`PND-AUDIO-004`）；④ 12 路→25 喇叭物理映射 / 延时对齐验收（`PND-AUDIO-031`）；⑤ 150 包自检 / 12ch 回采 / 30 分钟长稳（本轮未测）。
