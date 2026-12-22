package com.xiaota.globaleffectpoc

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Global AudioEffect PoC（独立工程，不在 src/ 主线内）。
 *
 * 目的：验证普通 APK（仅 MODIFY_AUDIO_SETTINGS，无 root、不改系统）能否用全局 AudioEffect /
 * Equalizer 处理「其他音乐 App」的音频。所有 AudioEffect 操作串行在单线程 worker 上执行，
 * 避免主线程卡顿并保证日志顺序；UI 状态全部由 worker 的 snapshot 回传。
 */
class MainActivity : Activity() {

    private lateinit var tvHeader: TextView
    private lateinit var tvPrimaryStatus: TextView
    private lateinit var btnQueryEffects: Button
    private lateinit var tvEffectsSummary: TextView
    private lateinit var btnAttachZero: Button
    private lateinit var etSession: EditText
    private lateinit var btnAttachSession: Button
    private lateinit var etScanStart: EditText
    private lateinit var etScanEnd: EditText
    private lateinit var btnScan: Button
    private lateinit var btnGenerateSession: Button
    private lateinit var tvAttachResult: TextView
    private lateinit var swEnable: Switch
    private lateinit var btnReadStatus: Button
    private lateinit var btnRelease: Button
    private lateinit var spPreset: Spinner
    private lateinit var btnApplyPreset: Button
    private lateinit var btnFlat: Button
    private lateinit var btnMin: Button
    private lateinit var btnMax: Button
    private lateinit var tvControlStatus: TextView
    private lateinit var bandContainer: LinearLayout
    private lateinit var btnToneToggle: Button
    private lateinit var btnControlSync: Button
    private lateinit var btnControlRelease: Button
    private lateinit var tvToneStatus: TextView
    private lateinit var tvPerf: TextView
    private lateinit var btnCpu: Button
    private lateinit var btnClearLog: Button
    private lateinit var btnCopyLog: Button
    private lateinit var tvLogPath: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var tvLog: TextView

    private val engine = EffectEngine()
    private val tone = TonePlayer()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "poc-effect-op") }
    private val main = Handler(Looper.getMainLooper())

    private val logLines = ArrayDeque<String>()
    private lateinit var logFile: File

    private class BandRow(val band: Short, val seek: SeekBar, val value: TextView)

    private val bandRows = mutableListOf<BandRow>()
    private var bandSignature = ""
    private var presetSignature = ""

    private var uiUpdating = false
    private var primaryState: EffectEngine.SlotState? = null
    private var controlState: EffectEngine.SlotState? = null

    private var lastAttachMs: Double? = null
    private var lastEnableMs: Double? = null
    private var bandOpCount = 0
    private var lastBandMs: Double? = null
    private var sumBandMs = 0.0
    private var maxBandMs = 0.0
    private var lastCpuText = "-"
    private var cpuSampling = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()

        val dir = getExternalFilesDir("logs") ?: File(filesDir, "logs")
        if (!dir.exists()) dir.mkdirs()
        logFile = File(dir, "poc_log.txt")
        tvLogPath.text = "日志文件（可 adb pull）: ${logFile.absolutePath}"

        val pkgVer = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
        tvHeader.text = "Global AudioEffect PoC v$pkgVer · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "包名: $packageName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "MODIFY_AUDIO_SETTINGS: ${permissionSummary()} · 仅公开 AudioEffect/Equalizer API"

        setupListeners()
        updatePerfUi()
        log("INIT", "GlobalEffect PoC 启动 · 权限 MODIFY_AUDIO_SETTINGS=${permissionSummary()} · 日志=${logFile.absolutePath}")
        log("INIT", "提示：切到网易云/QQ/酷狗时不要把本 App 从最近任务划掉；PoC 未启用前台服务保活。")

        if (checkSelfPermission(Manifest.permission.MODIFY_AUDIO_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.MODIFY_AUDIO_SETTINGS), REQ_AUDIO_SETTINGS)
        }
        refreshSnapshots()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO_SETTINGS) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            log("INIT", "MODIFY_AUDIO_SETTINGS 申请结果: granted=$granted")
            tvHeader.text = "Global AudioEffect PoC · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                "包名: $packageName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                "MODIFY_AUDIO_SETTINGS: ${permissionSummary()} · 仅公开 AudioEffect/Equalizer API"
        }
    }

    override fun onDestroy() {
        tone.stop()
        try {
            worker.execute {
                engine.release(engine.primary)
                engine.release(engine.control)
            }
            worker.shutdown()
            worker.awaitTermination(500, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun bindViews() {
        tvHeader = findViewById(R.id.tv_header)
        tvPrimaryStatus = findViewById(R.id.tv_primary_status)
        btnQueryEffects = findViewById(R.id.btn_query_effects)
        tvEffectsSummary = findViewById(R.id.tv_effects_summary)
        btnAttachZero = findViewById(R.id.btn_attach_zero)
        etSession = findViewById(R.id.et_session)
        btnAttachSession = findViewById(R.id.btn_attach_session)
        etScanStart = findViewById(R.id.et_scan_start)
        etScanEnd = findViewById(R.id.et_scan_end)
        btnScan = findViewById(R.id.btn_scan)
        btnGenerateSession = findViewById(R.id.btn_generate_session)
        tvAttachResult = findViewById(R.id.tv_attach_result)
        swEnable = findViewById(R.id.sw_enable)
        btnReadStatus = findViewById(R.id.btn_read_status)
        btnRelease = findViewById(R.id.btn_release)
        spPreset = findViewById(R.id.sp_preset)
        btnApplyPreset = findViewById(R.id.btn_apply_preset)
        btnFlat = findViewById(R.id.btn_flat)
        btnMin = findViewById(R.id.btn_min)
        btnMax = findViewById(R.id.btn_max)
        tvControlStatus = findViewById(R.id.tv_control_status)
        bandContainer = findViewById(R.id.band_container)
        btnToneToggle = findViewById(R.id.btn_tone_toggle)
        btnControlSync = findViewById(R.id.btn_control_sync)
        btnControlRelease = findViewById(R.id.btn_control_release)
        tvToneStatus = findViewById(R.id.tv_tone_status)
        tvPerf = findViewById(R.id.tv_perf)
        btnCpu = findViewById(R.id.btn_cpu)
        btnClearLog = findViewById(R.id.btn_clear_log)
        btnCopyLog = findViewById(R.id.btn_copy_log)
        tvLogPath = findViewById(R.id.tv_log_path)
        logScroll = findViewById(R.id.log_scroll)
        tvLog = findViewById(R.id.tv_log)
        btnApplyPreset.isEnabled = false
    }

    private fun setupListeners() {
        btnQueryEffects.setOnClickListener { queryEffects() }
        btnAttachZero.setOnClickListener {
            etSession.setText("0")
            attachPrimary(0)
        }
        btnAttachSession.setOnClickListener {
            val sid = etSession.text.toString().trim().toIntOrNull()
            if (sid == null || sid < 0) {
                log("ATTACH", "session 输入非法: '${etSession.text}'")
                return@setOnClickListener
            }
            attachPrimary(sid)
        }
        btnScan.setOnClickListener { scanSessions() }
        btnGenerateSession.setOnClickListener { tryGenerateSession() }
        btnReadStatus.setOnClickListener {
            worker.execute {
                val p = engine.snapshot(engine.primary)
                val c = engine.snapshot(engine.control)
                ui {
                    log("STATE", stateLine(p))
                    if (c.attached) log("STATE", stateLine(c))
                    applySnapshots(p, c)
                }
            }
        }
        btnRelease.setOnClickListener { releaseSlot(engine.primary) }
        btnControlRelease.setOnClickListener { releaseSlot(engine.control) }
        btnApplyPreset.setOnClickListener { applySelectedPreset() }
        btnFlat.setOnClickListener { applyAllBands("zero") }
        btnMin.setOnClickListener { applyAllBands("min") }
        btnMax.setOnClickListener { applyAllBands("max") }
        swEnable.setOnCheckedChangeListener { _, isChecked ->
            if (uiUpdating) return@setOnCheckedChangeListener
            requestSetEnabled(isChecked)
        }
        btnToneToggle.setOnClickListener {
            if (tone.isPlaying) {
                stopTone()
            } else {
                tone.start { err ->
                    if (err == null) {
                        log("TONE", "测试音开始: AudioTrack session=${tone.sessionId} · 48000Hz/立体声/200Hz+1kHz+6kHz 低电平")
                    } else {
                        log("TONE", "测试音启动失败: $err")
                    }
                    refreshSnapshots()
                }
            }
        }
        btnControlSync.setOnClickListener { syncControlToTone() }
        btnCpu.setOnClickListener { sampleCpu() }
        btnClearLog.setOnClickListener {
            logLines.clear()
            tvLog.text = ""
            Toast.makeText(this, "界面日志已清空（文件日志保留）", Toast.LENGTH_SHORT).show()
        }
        btnCopyLog.setOnClickListener {
            val text = logLines.joinToString("\n")
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("global-effect-poc-log", text))
                Toast.makeText(this, "已复制 ${logLines.size} 行日志", Toast.LENGTH_SHORT).show()
            } else {
                log("LOG", "ClipboardManager 不可用")
            }
        }
    }

    // ---------------------------------------------------------------- 日志 / 线程

    private fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!isFinishing && !isDestroyed) block()
        } else {
            main.post { if (!isFinishing && !isDestroyed) block() }
        }
    }

    private fun log(tag: String, msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$ts [$tag] $msg"
        logLines.addLast(line)
        while (logLines.size > 800) logLines.removeFirst()
        ui {
            tvLog.text = logLines.joinToString("\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
        try {
            logFile.appendText(line + "\n")
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------- 权限 / 格式化

    private fun permissionSummary(): String =
        if (checkSelfPermission(Manifest.permission.MODIFY_AUDIO_SETTINGS) == PackageManager.PERMISSION_GRANTED) "已授予" else "未授予"

    private fun fmtMs(ms: Double): String = String.format(Locale.US, "%.2f ms", ms)

    private fun formatDb(mb: Int): String =
        if (mb == Int.MIN_VALUE) "读回失败" else String.format(Locale.US, "%+.1f dB", mb / 100.0)

    private fun formatFreq(hz: Int): String =
        if (hz >= 1000) String.format(Locale.US, "%.1fk", hz / 1000.0) else "${hz}Hz"

    private fun stateLine(s: EffectEngine.SlotState): String {
        if (!s.attached) return "${s.role}: 未挂载"
        val lv = s.bandLevelsMb.joinToString(", ") { formatDb(it) }
        return "${s.role}: session=${s.sessionId} id=${s.effectId} enabled=${s.enabled} hasControl=${s.hasControl} " +
            "bands=${s.bandCount} range=[${s.minMb},${s.maxMb}]mB presets=${s.presetNames.size} levels=[$lv]"
    }

    // ---------------------------------------------------------------- 效果挂载 / 探测

    private fun queryEffects() {
        worker.execute {
            try {
                val list = engine.queryEffects()
                ui {
                    log("QUERY", "AudioEffect.queryEffects() 返回 ${list.size} 条（系统支持的 effect 模板/引擎，不代表已挂载实例或链路）")
                    list.forEachIndexed { idx, d ->
                        log("QUERY", "#$idx name='${d.name}' type=${d.type} typeUuid=${d.typeUuid} uuid=${d.uuid} implementor='${d.implementor}' connectMode=${d.connectMode}")
                    }
                    val eqCount = list.count { it.type == "Equalizer" }
                    tvEffectsSummary.text = "系统支持 ${list.size} 个 effect 模板，其中 Equalizer: $eqCount（详单见日志）"
                }
            } catch (t: Throwable) {
                ui { log("QUERY", "queryEffects 异常: ${t.javaClass.name}: ${t.message}") }
            }
        }
    }

    private fun attachPrimary(sessionId: Int) {
        log("ATTACH", "开始挂载 Equalizer(priority=0, session=$sessionId) ...")
        worker.execute {
            val out = engine.attach(engine.primary, sessionId)
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                if (out.ok) {
                    log(
                        "ATTACH",
                        "创建成功: session=${out.sessionId} effectId=${out.effectId} bands=${out.bandCount} " +
                            "range=[${out.minMb},${out.maxMb}]mB presets=${out.presetCount} hasControl=${out.hasControl} " +
                            "enabled=${out.enabled} 耗时=${fmtMs(out.elapsedMs)}",
                    )
                    if (out.errorMessage != null) {
                        log("ATTACH", "警告: 构造成功但读取参数异常 ${out.errorClass}: ${out.errorMessage}")
                    }
                    tvAttachResult.text = "挂载成功: session=${out.sessionId} / effectId=${out.effectId} / bands=${out.bandCount} / ${fmtMs(out.elapsedMs)}"
                } else {
                    log(
                        "ATTACH",
                        "失败: session=${out.sessionId} ${out.errorClass}: ${out.errorMessage} 耗时=${fmtMs(out.elapsedMs)}",
                    )
                    tvAttachResult.text = "挂载失败: session=${out.sessionId}\n${out.errorClass}: ${out.errorMessage}\n耗时 ${fmtMs(out.elapsedMs)}"
                }
                lastAttachMs = out.elapsedMs
                updatePerfUi()
                applySnapshots(p, c)
            }
        }
    }

    private fun releaseSlot(slot: EffectEngine.Slot) {
        worker.execute {
            val wasAttached = slot.attached
            val sid = slot.sessionId
            val ms = engine.release(slot)
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                log(
                    "ATTACH",
                    if (wasAttached) "已释放 ${slot.role} Equalizer (session=$sid, ${fmtMs(ms)})" else "${slot.role} 未挂载，无需释放",
                )
                applySnapshots(p, c)
            }
        }
    }

    private fun scanSessions() {
        val start = etScanStart.text.toString().trim().toIntOrNull()
        val end = etScanEnd.text.toString().trim().toIntOrNull()
        if (start == null || end == null || start < 0 || end < start) {
            log("SCAN", "扫描范围非法: '${etScanStart.text}'..'${etScanEnd.text}'")
            return
        }
        if (end - start > 256) {
            log("SCAN", "扫描范围过大（${end - start + 1} 个），请限制在 257 个以内")
            return
        }
        log("SCAN", "开始扫描 session $start..$end（逐个尝试 Equalizer(0, sid)，成功即释放；不保持挂载）...")
        worker.execute {
            val ok = mutableListOf<Int>()
            val errors = linkedMapOf<String, Int>()
            val t0 = System.nanoTime()
            for (sid in start..end) {
                val r = engine.probeSession(sid)
                if (r.ok) {
                    ok.add(sid)
                } else {
                    val key = "${r.errorClass}: ${r.errorMessage}"
                    errors[key] = (errors[key] ?: 0) + 1
                }
            }
            val elapsed = (System.nanoTime() - t0) / 1e6
            ui {
                log("SCAN", "扫描完成 ${start}..$end 耗时=${fmtMs(elapsed)}；可创建=[${ok.joinToString(",")}]")
                errors.forEach { (k, v) -> log("SCAN", "失败 $v 次: $k") }
                if (ok.isNotEmpty()) {
                    etSession.setText(ok.first().toString())
                    tvAttachResult.text = "扫描 ${start}..$end 发现可创建 session: ${ok.joinToString(",")}（探测实例已释放）\n" +
                        "判读：若范围内全部成功，说明 createEffect 不校验 session 是否存在；若仅部分成功，成功项更可能是活跃 session。仍需人耳/dumpsys 确认。"
                } else {
                    tvAttachResult.text = "扫描 ${start}..$end 无可创建 session（全部失败）"
                }
            }
        }
    }

    private fun tryGenerateSession() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am == null) {
            log("GEN", "AudioManager 不可用")
            return
        }
        val sid = try {
            am.generateAudioSessionId()
        } catch (t: Throwable) {
            log("GEN", "generateAudioSessionId 异常: ${t.javaClass.name}: ${t.message}")
            return
        }
        etSession.setText(sid.toString())
        log("GEN", "AudioManager.generateAudioSessionId() -> $sid（未播放音频的新 session，用于探测是否可对任意 session 建 effect）")
        worker.execute {
            val r = engine.probeSession(sid)
            ui {
                if (r.ok) {
                    log("GEN", "对 session=$sid 创建 Equalizer 成功 (effectId=${r.effectId}, ${fmtMs(r.elapsedMs)})——仅说明可创建，不代表有音频经过或能听到")
                } else {
                    log("GEN", "对 session=$sid 创建 Equalizer 失败: ${r.errorClass}: ${r.errorMessage} (${fmtMs(r.elapsedMs)})")
                }
            }
        }
    }

    // ---------------------------------------------------------------- 开关 / 频段 / 预设

    private fun requestSetEnabled(want: Boolean) {
        log("EQ", "请求 setEnabled($want) ...")
        worker.execute {
            val slots = engine.attachedSlots
            if (slots.isEmpty()) {
                val p = engine.snapshot(engine.primary)
                val c = engine.snapshot(engine.control)
                ui {
                    log("EQ", "未挂载任何 effect，忽略 setEnabled($want)")
                    applySnapshots(p, c)
                }
                return@execute
            }
            val outs = slots.map { engine.setEnabled(it, want) }
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                outs.forEach { o ->
                    val msg = if (o.ok) {
                        val mismatch = o.enabled != null && o.enabled != want
                        "setEnabled($want) -> ${EffectEngine.effectCodeName(o.returnCode)} 读回 enabled=${o.enabled} hasControl=${o.hasControl} (${fmtMs(o.elapsedMs)})" +
                            if (mismatch) " ⚠ 返回 SUCCESS 但读回与请求不一致（疑似静默 no-op/失去控制）" else ""
                    } else {
                        "setEnabled($want) -> FAIL code=${EffectEngine.effectCodeName(o.returnCode)} err=${o.error ?: "-"} (${fmtMs(o.elapsedMs)})"
                    }
                    log("EQ", "[${o.role}] $msg")
                }
                outs.forEach { recordEnableOp(it) }
                applySnapshots(p, c)
            }
        }
    }

    private fun commitBandLevel(band: Short, mb: Short) {
        worker.execute {
            val slots = engine.attachedSlots
            if (slots.isEmpty()) {
                ui { log("EQ", "未挂载任何 effect，忽略 band 调整") }
                return@execute
            }
            val outs = slots.map { engine.setBandLevel(it, band, mb) }
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                outs.forEach { o ->
                    val msg = if (o.ok) {
                        val mismatch = o.readbackMb != null && o.readbackMb != o.requestedMb
                        "setBandLevel(b$band, ${formatDb(o.requestedMb ?: mb.toInt())}) -> OK(无异常) 读回=${o.readbackMb?.let { formatDb(it) } ?: "读取失败"} (${fmtMs(o.elapsedMs)})" +
                            if (mismatch) " ⚠ 读回与请求不一致" else ""
                    } else {
                        "setBandLevel(b$band, ${formatDb(o.requestedMb ?: mb.toInt())}) -> FAIL ${o.error} (${fmtMs(o.elapsedMs)})"
                    }
                    log("EQ", "[${o.role}] $msg")
                }
                recordBandOps(outs)
                applySnapshots(p, c)
            }
        }
    }

    private fun applyAllBands(mode: String) {
        worker.execute {
            val slots = engine.attachedSlots
            if (slots.isEmpty()) {
                ui { log("EQ", "未挂载任何 effect，无法整段设置") }
                return@execute
            }
            val bandOps = mutableListOf<EffectEngine.OpOutcome>()
            var targetDesc = "-"
            for (slot in slots) {
                if (slot.bandCount <= 0) continue
                val target = when (mode) {
                    "min" -> slot.minMb.toInt()
                    "max" -> slot.maxMb.toInt()
                    else -> 0.coerceIn(slot.minMb.toInt(), slot.maxMb.toInt())
                }
                targetDesc = formatDb(target)
                for (b in 0 until slot.bandCount) {
                    bandOps.add(engine.setBandLevel(slot, b.toShort(), target.toShort()))
                }
            }
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                val fail = bandOps.firstOrNull { !it.ok }
                val last = bandOps.lastOrNull()
                log(
                    "EQ",
                    "整段设置 mode=$mode → $targetDesc，写入 ${bandOps.size} 次，" +
                        (if (fail == null) "均无异常" else "有失败: ${fail.error}") +
                        "，末次读回=${last?.readbackMb?.let { formatDb(it) } ?: "-"}",
                )
                recordBandOps(bandOps)
                applySnapshots(p, c)
            }
        }
    }

    private fun applySelectedPreset() {
        val idx = spPreset.selectedItemPosition
        if (idx < 0) {
            log("EQ", "无预设可选")
            return
        }
        worker.execute {
            val slots = engine.attachedSlots
            if (slots.isEmpty()) {
                ui { log("EQ", "未挂载任何 effect，无法应用预设") }
                return@execute
            }
            val results = mutableListOf<String>()
            for (slot in slots) {
                if (idx >= slot.presetNames.size) {
                    results.add("[${slot.role}] 跳过：无预设 $idx")
                    continue
                }
                val before = engine.snapshot(slot).bandLevelsMb.joinToString(",") { formatDb(it) }
                val out = engine.usePreset(slot, idx.toShort())
                val after = engine.snapshot(slot).bandLevelsMb.joinToString(",") { formatDb(it) }
                results.add(
                    "[${slot.role}] usePreset($idx '${slot.presetNames[idx]}') " +
                        (if (out.ok) "OK(无异常)" else "FAIL ${out.error}") +
                        " ${fmtMs(out.elapsedMs)}; before=[$before] after=[$after]",
                )
            }
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                results.forEach { log("EQ", it) }
                applySnapshots(p, c)
            }
        }
    }

    // ---------------------------------------------------------------- 测试音对照组

    private fun stopTone() {
        tone.stop()
        worker.execute {
            val hadControl = engine.control.attached
            if (hadControl) engine.release(engine.control)
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                log("TONE", "测试音已停止" + if (hadControl) "，并释放对照组 Equalizer" else "")
                applySnapshots(p, c)
            }
        }
    }

    private fun syncControlToTone() {
        val sid = tone.sessionId
        if (!tone.isPlaying || sid <= 0) {
            log("CTRL", "请先播放测试音（当前无有效 AudioTrack session）")
            return
        }
        val base = primaryState
        val usePrimary = base != null && base.attached && base.bandLevelsMb.isNotEmpty()
        val levels = if (usePrimary) base!!.bandLevelsMb else emptyList()
        val wantEnabled = if (usePrimary) base!!.enabled else true
        log("CTRL", "开始挂载对照组 Equalizer 到测试音 session=$sid（同步来源: ${if (usePrimary) "全局设置" else "默认平直+启用"}）...")
        worker.execute {
            val out = engine.attach(engine.control, sid)
            val bandOps = mutableListOf<EffectEngine.OpOutcome>()
            var enableOut: EffectEngine.OpOutcome? = null
            if (out.ok) {
                val c = engine.control
                for (b in 0 until c.bandCount) {
                    val target = if (usePrimary && levels.size == c.bandCount && levels[b] != Int.MIN_VALUE) levels[b] else 0
                    bandOps.add(engine.setBandLevel(c, b.toShort(), target.toShort()))
                }
                enableOut = engine.setEnabled(c, wantEnabled)
            }
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui {
                if (out.ok) {
                    log(
                        "CTRL",
                        "对照组挂载成功: session=$sid effectId=${out.effectId} bands=${out.bandCount} " +
                            "range=[${out.minMb},${out.maxMb}]mB 频段写入 ${bandOps.size} 次 enabled=$wantEnabled ${fmtMs(out.elapsedMs)}",
                    )
                    if (out.errorMessage != null) {
                        log("CTRL", "警告: 参数读取异常 ${out.errorClass}: ${out.errorMessage}")
                    }
                } else {
                    log("CTRL", "对照组挂载失败: session=$sid ${out.errorClass}: ${out.errorMessage} ${fmtMs(out.elapsedMs)}")
                }
                lastAttachMs = out.elapsedMs
                recordBandOps(bandOps)
                enableOut?.let {
                    recordEnableOp(it)
                    log(
                        "CTRL",
                        "[${it.role}] setEnabled($wantEnabled) -> ${EffectEngine.effectCodeName(it.returnCode)} " +
                            "读回 enabled=${it.enabled} hasControl=${it.hasControl} (${fmtMs(it.elapsedMs)})",
                    )
                }
                updatePerfUi()
                applySnapshots(p, c)
            }
        }
    }

    // ---------------------------------------------------------------- 性能采样

    private fun recordEnableOp(o: EffectEngine.OpOutcome) {
        lastEnableMs = o.elapsedMs
        updatePerfUi()
    }

    private fun recordBandOps(ops: List<EffectEngine.OpOutcome>) {
        for (o in ops) {
            if (o.requestedMb == null) continue
            bandOpCount++
            lastBandMs = o.elapsedMs
            sumBandMs += o.elapsedMs
            if (o.elapsedMs > maxBandMs) maxBandMs = o.elapsedMs
        }
        updatePerfUi()
    }

    private fun updatePerfUi() {
        val attach = lastAttachMs?.let { fmtMs(it) } ?: "-"
        val enable = lastEnableMs?.let { fmtMs(it) } ?: "-"
        val band = if (bandOpCount == 0) {
            "-"
        } else {
            "最近 ${fmtMs(lastBandMs ?: 0.0)} / 平均 ${fmtMs(sumBandMs / bandOpCount)} / 最大 ${fmtMs(maxBandMs)} (n=$bandOpCount)"
        }
        tvPerf.text = "挂载耗时: $attach | setEnabled: $enable\nsetBandLevel: $band\n本进程 CPU: $lastCpuText"
    }

    private data class ProcStat(val utime: Long, val stime: Long)

    private fun readProcStat(): ProcStat {
        val s = File("/proc/self/stat").readText()
        val idx = s.lastIndexOf(')')
        // ')' 之后从 field 3(state) 开始：field 14(utime) -> index 11，field 15(stime) -> index 12
        val parts = s.substring(idx + 2).trim().split(Regex("\\s+"))
        return ProcStat(parts[11].toLong(), parts[12].toLong())
    }

    private fun sampleCpu() {
        if (cpuSampling) return
        cpuSampling = true
        btnCpu.isEnabled = false
        log("CPU", "开始 2s 本进程 CPU 采样（/proc/self/stat，100Hz tick、单核 100% 口径）...")
        Thread({
            try {
                val a = readProcStat()
                Thread.sleep(2000)
                val b = readProcStat()
                val deltaTicks = (b.utime + b.stime) - (a.utime + a.stime)
                val cpuPct = deltaTicks / 100.0 / 2.0 * 100.0
                val msg = "本进程 CPU=${String.format(Locale.US, "%.2f", cpuPct)}%（Δ=${deltaTicks} ticks/2s；effect 实际在 audioserver 执行，audioserver CPU 需 adb 查看 top）"
                ui {
                    cpuSampling = false
                    btnCpu.isEnabled = true
                    lastCpuText = "${String.format(Locale.US, "%.2f", cpuPct)}%"
                    log("CPU", msg)
                    updatePerfUi()
                }
            } catch (t: Throwable) {
                ui {
                    cpuSampling = false
                    btnCpu.isEnabled = true
                    log("CPU", "CPU 采样失败: ${t.javaClass.name}: ${t.message}")
                }
            }
        }, "poc-cpu").start()
    }

    // ---------------------------------------------------------------- 快照 → UI

    private fun refreshSnapshots() {
        worker.execute {
            val p = engine.snapshot(engine.primary)
            val c = engine.snapshot(engine.control)
            ui { applySnapshots(p, c) }
        }
    }

    private fun applySnapshots(p: EffectEngine.SlotState, c: EffectEngine.SlotState) {
        primaryState = p
        controlState = c

        val controlSuffix = if (c.attached) {
            " ｜ 对照组: session=${c.sessionId} enabled=${c.enabled} hasControl=${c.hasControl} bands=${c.bandCount}"
        } else {
            ""
        }
        tvPrimaryStatus.text = if (!p.attached) {
            "全局 effect: 未挂载（尝试 session 0 或输入目标 session）$controlSuffix"
        } else {
            "全局 effect: 已挂载 session=${p.sessionId} / id=${p.effectId} / enabled=${p.enabled} / hasControl=${p.hasControl} / bands=${p.bandCount} (${p.minMb}..${p.maxMb} mB)$controlSuffix"
        }

        uiUpdating = true
        val ref = if (p.attached) p else c
        swEnable.isEnabled = ref.attached
        swEnable.isChecked = ref.attached && ref.enabled
        uiUpdating = false

        // 频段区：优先全局；全局不可用时用对照组，保证对照组也能独立验证 EQ。
        val uiSlot: EffectEngine.SlotState? = when {
            p.attached && p.bandCount > 0 -> p
            c.attached && c.bandCount > 0 -> c
            else -> null
        }
        if (uiSlot == null) {
            if (bandSignature.isNotEmpty() || bandRows.isNotEmpty()) {
                bandContainer.removeAllViews()
                bandRows.clear()
                bandSignature = ""
            }
            if (bandContainer.childCount == 0) {
                addBandHint("未挂载可用频段：挂载全局 session 或挂载对照组后显示滑杆")
            }
            presetSignature = ""
            spPreset.adapter = null
            btnApplyPreset.isEnabled = false
        } else {
            val sig = "${uiSlot.role}|${uiSlot.sessionId}|${uiSlot.bandCount}|${uiSlot.minMb}|${uiSlot.maxMb}|${uiSlot.centerFreqHz.joinToString(",")}"
            if (sig != bandSignature) {
                bandSignature = sig
                rebuildBands(uiSlot)
            }
            uiUpdating = true
            for (row in bandRows) {
                val mb = uiSlot.bandLevelsMb.getOrNull(row.band.toInt())
                if (mb != null && mb != Int.MIN_VALUE) {
                    val step = (mb - uiSlot.minMb) / BAND_STEP_MB
                    row.seek.progress = step.coerceIn(0, row.seek.max)
                    row.value.text = formatDb(mb)
                } else {
                    row.value.text = "读回失败"
                }
            }
            uiUpdating = false

            val psig = uiSlot.presetNames.joinToString("|")
            if (psig != presetSignature) {
                presetSignature = psig
                val labels = uiSlot.presetNames.mapIndexed { i, n -> "[$i] $n" }
                val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                spPreset.adapter = adapter
            }
            btnApplyPreset.isEnabled = uiSlot.presetNames.isNotEmpty()
        }

        tvControlStatus.text = "状态:\n${stateLine(p)}\n${stateLine(c)}"
        btnControlRelease.isEnabled = c.attached
        btnControlSync.isEnabled = tone.isPlaying
        btnToneToggle.text = if (tone.isPlaying) "停止测试音" else "播放测试音"
        tvToneStatus.text = if (tone.isPlaying) {
            "测试音播放中 · AudioTrack session=${tone.sessionId}（切到本 App 外不会停；返回本 App 点停止）"
        } else {
            "测试音未播放（200Hz + 1kHz + 6kHz，48kHz/立体声）"
        }
    }

    private fun addBandHint(text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 12f
            setPadding(0, 8, 0, 8)
            setTextColor(0xFF666666.toInt())
        }
        bandContainer.addView(tv)
    }

    private fun rebuildBands(slot: EffectEngine.SlotState) {
        bandContainer.removeAllViews()
        bandRows.clear()
        addBandHint("频段控制（拖动松手写入；范围 ${slot.minMb}..${slot.maxMb} mB，步进 ${BAND_STEP_MB / 100} dB），来源=${slot.role} session=${slot.sessionId}")
        val spanMb = slot.maxMb - slot.minMb
        if (spanMb <= 0) {
            addBandHint("频段范围异常（span=$spanMb mB），无法调节")
            return
        }
        val steps = (spanMb / BAND_STEP_MB).coerceAtLeast(1)
        for (i in 0 until slot.bandCount) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val freq = slot.centerFreqHz.getOrElse(i) { 0 }
            val name = TextView(this).apply {
                text = "B$i ${formatFreq(freq)}"
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val seek = SeekBar(this).apply {
                max = steps
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val value = TextView(this).apply {
                text = formatDb(0)
                textSize = 12f
                gravity = Gravity.END
                typeface = Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val bandIndex = i.toShort()
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || uiUpdating) return
                    val mb = (slot.minMb + progress * BAND_STEP_MB).coerceAtMost(slot.maxMb)
                    value.text = formatDb(mb)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val progress = seekBar?.progress ?: return
                    val mb = (slot.minMb + progress * BAND_STEP_MB).coerceAtMost(slot.maxMb).toShort()
                    commitBandLevel(bandIndex, mb)
                }
            })
            row.addView(name)
            row.addView(seek)
            row.addView(value)
            bandContainer.addView(row)
            bandRows.add(BandRow(bandIndex, seek, value))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val REQ_AUDIO_SETTINGS = 100
        private const val BAND_STEP_MB = 100
    }
}
