# Global Effect PoC（全局 AudioEffect 可行性验证）

独立最小 Android 工程（不属于 `src/` 主线，不依赖 `:engine` / `:app`），用于验证普通 APK（仅 `MODIFY_AUDIO_SETTINGS`、无 root、不改系统）能否用 `AudioEffect` / `Equalizer` 处理其他音乐 App 的音频。

- 结论、限制、安装与测试步骤、结果记录表：见 [REPORT.md](REPORT.md)
- 交付 APK（本地构建产物，已 gitignore）：`dist/global-effect-poc-debug.apk`

## 构建

```bash
export JAVA_HOME=<JDK 17>
export ANDROID_HOME=<Android SDK（platforms/android-35、build-tools 35.0.0）>
export PATH=$JAVA_HOME/bin:<gradle-8.9>/bin:$PATH
cd tools/global-effect-poc
gradle :app:assembleDebug --no-daemon
cp app/build/outputs/apk/debug/app-debug.apk dist/global-effect-poc-debug.apk
```

版本：Kotlin 2.0.21 / JDK 17 / AGP 8.7.3 / Gradle 8.9 / compileSdk 35 / minSdk 26 / targetSdk 35。依赖仅 Kotlin stdlib。

## 界面速查

1. **① 探测与挂载**：`queryEffects()` 列表；尝试挂载 session 0；输入任意 session 挂载；扫描 1..N 可创建 session；`generateAudioSessionId()` 探测。
2. **② 效果控制**：`setEnabled` 开关、读取状态、释放；预设；「全平 0 dB / 全部最低 / 全部最高」；每频段滑杆（松手写入，显示读回）。
3. **③ 自带测试音对照组**：播放 200Hz+1kHz+6kHz 测试音（48 kHz 立体声），把 EQ 挂到本 App 的 AudioTrack session 作对照。
4. **④ 延迟 / CPU / 日志**：挂载与参数调用耗时、本进程 CPU 2 s 采样、可复制日志；日志同步写入
   `Android/data/com.xiaota.globaleffectpoc/files/logs/poc_log.txt`。

注意：API 成功/读回正常不等于实际出声变化，判定必须结合人耳、外部测量与 `dumpsys media.audio_flinger`（详见 REPORT.md）。
