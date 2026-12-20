package com.xiaota.engine.bus16

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 原厂 DSP 快照（HYBRID / FACTORY_IN_CHAIN 口径）。
 *
 * 只保存可写接口读回的字段；不包含任何猜测的物理映射/延时/极性表。
 * 默认 surround=2 是当前快照与最稳候选（CON-AUDIO-004/023）；s1 会激活用户 EQ，必须写平并读回。
 */
@Serializable
data class FactorySnapshot(
    /** 9 段 EQ（b0..b8）；b8 16 kHz 无可靠数据，只按读回值原样保存/恢复。 */
    val eq: List<Int> = List(9) { 0 },
    val surround: Int = 2,
    val loudness: Int = 0,
    val smartVolume: Int = 0,
    val volumeAdaptive: Boolean = false,
    val headrest: Int = 0,
)

/**
 * 原厂音频 SDK 可写接口抽象（真实反射封装由原厂系统集成工程师负责；沙盒用 fake 验证逻辑）。
 */
interface FactoryAudioControl {
    fun isAvailable(): Boolean

    /** 读取当前原厂快照；不可用时返回 null。 */
    fun readSnapshot(): FactorySnapshot?

    /** 写 9 段 EQ（旧 seteq + Basic seteqbasic 双写；surround=1 下两路径等效）。 */
    fun writeEq(eq: List<Int>): Boolean

    /** 写 surround 模式（默认 2；切 1 必须同时写平 EQ 并读回）。 */
    fun writeSurround(mode: Int): Boolean

    /** 恢复完整快照（EQ + surround + 其余开关）。 */
    fun restoreSnapshot(snapshot: FactorySnapshot): Boolean
}

/** 持久化 dirty journal：pin 前落盘基线；强杀/异常后下次启动先恢复旧快照并读回。 */
interface FactoryJournalStore {
    fun loadPendingRestore(): FactorySnapshot?
    fun savePendingRestore(snapshot: FactorySnapshot)
    fun clearPendingRestore()
}

class InMemoryFactoryJournalStore : FactoryJournalStore {
    @Volatile
    private var pending: FactorySnapshot? = null

    override fun loadPendingRestore(): FactorySnapshot? = pending
    override fun savePendingRestore(snapshot: FactorySnapshot) { pending = snapshot }
    override fun clearPendingRestore() { pending = null }
}

/** 文件持久化 journal（进程被杀后仍可恢复；JSON 文本，不存敏感信息）。 */
class FileFactoryJournalStore(private val file: File) : FactoryJournalStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    override fun loadPendingRestore(): FactorySnapshot? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString<FactorySnapshot>(file.readText())
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    override fun savePendingRestore(snapshot: FactorySnapshot) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(snapshot))
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    @Synchronized
    override fun clearPendingRestore() {
        if (file.exists()) file.delete()
    }
}

sealed class PinResult {
    data class Success(val baseline: FactorySnapshot) : PinResult()
    data class Failed(val reason: String, val restored: Boolean) : PinResult()
}

sealed class RestoreResult {
    data class Success(val snapshot: FactorySnapshot) : RestoreResult()
    data class Failed(val reason: String) : RestoreResult()
}

/**
 * 启动 pin / 退出恢复控制器：
 *
 *  1. 启动先读当前快照（新会话基线，绝不使用重启前缓存的旧快照作为新基线）；
 *  2. 若 journal 有上次强杀遗留的 dirty 基线：先恢复旧快照并读回校验，成功后才清 journal；
 *  3. pin：落盘 dirty journal → 写 EQ 全 0 + 配置 surround → 等待 100–300 ms → 读回校验；
 *     读回不一致立即恢复基线并读回校验，返回失败；
 *  4. 正常 stop：恢复基线 + 读回校验 + 清 journal；异常退出靠下次启动 journal 兜底；
 *  5. 支持 shutdown hook 注册/移除。
 */
class FactoryPinController(
    private val control: FactoryAudioControl,
    private val store: FactoryJournalStore,
    private val configuredSurround: Int = 2,
    private val requiredEqBands: Int = 9,
    private val settleDelayMs: Long = 200L,
    private val sleeper: (Long) -> Unit = { ms -> if (ms > 0) Thread.sleep(ms) },
) {
    private var sessionBaseline: FactorySnapshot? = null
    private var pinned = false
    private var shutdownHook: Thread? = null

    val isPinned: Boolean get() = pinned
    val baseline: FactorySnapshot? get() = sessionBaseline

    /**
     * 启动恢复：若 journal 有 dirty 记录，先恢复旧快照并读回校验。
     * 返回 null 表示无 dirty 记录；否则返回恢复结果。
     */
    fun recoverPreviousSession(): RestoreResult? {
        val pending = store.loadPendingRestore() ?: return null
        val wrote = control.restoreSnapshot(pending)
        val readback = control.readSnapshot()
        if (!wrote || readback == null || readback != pending) {
            return RestoreResult.Failed(
                "recover previous session failed: wrote=$wrote readback=$readback expected=$pending",
            )
        }
        store.clearPendingRestore()
        return RestoreResult.Success(pending)
    }

    /** 读取当前原厂快照作为本次会话恢复基线（新会话，必须实时读，不用旧缓存）。 */
    fun captureCurrentBaseline(): FactorySnapshot? = control.readSnapshot()

    /**
     * 启动 pin：读当前快照落盘 → 写 EQ 全 0 + configured surround → 等 100–300 ms → 读回校验。
     * 读回不一致中止并恢复基线。
     */
    fun pin(): PinResult {
        if (!control.isAvailable()) {
            return PinResult.Failed("factory audio control unavailable", restored = false)
        }
        val baseline = captureCurrentBaseline()
            ?: return PinResult.Failed("factory snapshot unavailable", restored = false)
        val zeroEq = List(requiredEqBands) { 0 }
        store.savePendingRestore(baseline)
        sessionBaseline = baseline

        val wroteEq = control.writeEq(zeroEq)
        val wroteSurround = control.writeSurround(configuredSurround)
        if (settleDelayMs > 0) sleeper(settleDelayMs)
        val readback = control.readSnapshot()
        val ok = wroteEq && wroteSurround && readback != null &&
            readback.eq == zeroEq && readback.surround == configuredSurround
        if (!ok) {
            val reason = "pin readback mismatch: wroteEq=$wroteEq wroteSurround=$wroteSurround " +
                "readback=$readback expectedEq=$zeroEq expectedSurround=$configuredSurround"
            val restored = restoreInternal(clearJournal = true)
            return PinResult.Failed(reason, restored)
        }
        pinned = true
        return PinResult.Success(baseline)
    }

    /** 正常退出/异常中止：恢复本次会话基线并读回校验，成功后清 dirty journal。 */
    fun restore(): RestoreResult {
        val baseline = sessionBaseline ?: store.loadPendingRestore()
            ?: return RestoreResult.Failed("no baseline to restore")
        val wrote = control.restoreSnapshot(baseline)
        val readback = control.readSnapshot()
        if (!wrote || readback == null || readback != baseline) {
            return RestoreResult.Failed(
                "restore readback mismatch: wrote=$wrote readback=$readback expected=$baseline",
            )
        }
        store.clearPendingRestore()
        sessionBaseline = null
        pinned = false
        return RestoreResult.Success(baseline)
    }

    /** 恢复并读回校验，返回是否成功（内部用）。 */
    private fun restoreInternal(clearJournal: Boolean): Boolean {
        val baseline = sessionBaseline ?: store.loadPendingRestore() ?: return false
        val wrote = control.restoreSnapshot(baseline)
        val readback = control.readSnapshot()
        val ok = wrote && readback == baseline
        if (ok) {
            if (clearJournal) store.clearPendingRestore()
            sessionBaseline = null
            pinned = false
        }
        return ok
    }

    /** 注册 JVM shutdown hook（退出 try/finally 之外的兜底；强杀仍靠下次启动 journal）。 */
    @Synchronized
    fun installShutdownHook() {
        if (shutdownHook != null) return
        val hook = Thread({
            try {
                if (pinned || store.loadPendingRestore() != null) restore()
            } catch (_: Throwable) {
                // shutdown 阶段不得抛异常
            }
        }, "xiaota-factory-restore")
        try {
            Runtime.getRuntime().addShutdownHook(hook)
            shutdownHook = hook
        } catch (_: Throwable) {
            shutdownHook = null
        }
    }

    @Synchronized
    fun removeShutdownHook() {
        val hook = shutdownHook ?: return
        shutdownHook = null
        try {
            Runtime.getRuntime().removeShutdownHook(hook)
        } catch (_: Throwable) {
            // JVM 正在关闭时 remove 会抛 IllegalStateException，忽略
        }
    }
}
