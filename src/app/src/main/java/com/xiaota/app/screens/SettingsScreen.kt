package com.xiaota.app.screens

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aurora06.source.QqPtlogin
import com.aurora06.source.QrLoginKey
import com.aurora06.source.QrLoginState
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
import com.xiaota.app.BuildConfig
import com.xiaota.app.DiagnosticsUiState
import com.xiaota.app.EngineDiagnosticsUiState
import com.xiaota.app.QrCodeEncoder
import com.xiaota.core.source.CookieLoginOutcome
import com.xiaota.core.source.GUEST_TRIAL_LABEL
import com.xiaota.core.source.LOGINABLE_SOURCES
import com.xiaota.core.source.LoginMethod
import com.xiaota.core.source.loginMethodOf
import com.xiaota.engine.api.EngineSpec
import com.xiaota.feature.engine.EngineUiState
import com.xiaota.feature.sources.SourceManageUiState
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 设置页 = 引擎状态（路由 / degraded / diagnosticsJson）+ 音源账号登录（QQ / 网易云 / 酷狗）
 * + 逐源诊断。
 *
 * 登录全部走扫码，不提供任何 Cookie 粘贴入口：
 *  - 网易云 / 酷狗：套件 QrLogin（生成二维码 + 2 秒轮询，成功自动落盘）；
 *  - QQ 音乐：原生 ptlogin2 扫码（ptqrshow 返回 PNG 直显，不引二维码库；2 秒轮询 ptqrlogin；
 *    成功换票后写入本机会话），原生 403/异常时可切到 WebView 兜底页扫码，由 CookieManager 自动捕获登录态；
 *    诊断信息（状态码/errcode/域名/时间/脱敏 Cookie 名）可展开查看。
 * 登录态落盘后冷启自动恢复，只有用户主动退出登录才清除；未登录标「游客 / 试听 30s」。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SettingsScreen(
    health: List<SourceHealth>,
    diagnostics: DiagnosticsUiState,
    engine: EngineUiState,
    onRefreshHealth: () -> Unit,
    onRunDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    engineDiagnostics: EngineDiagnosticsUiState = EngineDiagnosticsUiState(),
    sourceManage: SourceManageUiState = SourceManageUiState(),
    onRefreshEngineDiagnostics: () -> Unit = {},
    expiredSources: Set<Source> = emptySet(),
    onCreateQrLogin: suspend (Source) -> Result<QrLoginKey> = {
        Result.failure(IllegalStateException("扫码登录未接入"))
    },
    onCheckQrLogin: suspend (Source, String) -> QrLoginState = { _, _ ->
        QrLoginState.Failed("扫码登录未接入")
    },
    qqLoginDiagnostics: List<String> = emptyList(),
    playbackDiagnostics: List<String> = emptyList(),
    onWebCookieLogin: suspend (String) -> CookieLoginOutcome = {
        CookieLoginOutcome(false, error = "网页扫码登录未接入")
    },
    onLogout: (Source) -> Unit = {},
) {
    var qrDialogSource by remember { mutableStateOf<Source?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(AuroraRadius.input))
                .background(AuroraColors.Panel.copy(alpha = 0.72f))
                .padding(horizontal = AuroraSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "引擎", style = AuroraType.title, color = AuroraColors.TextPrimary)
            Spacer(Modifier.width(AuroraSpacing.sm))
            Text(
                text = "API v${EngineSpec.API_VERSION} · ${engine.activePresetName} · " +
                    (engine.selfTest?.let { if (it.passed) "自检通过" else "自检未通过" } ?: "未自检") +
                    if (engine.degraded) " · degraded" else "",
                style = AuroraType.caption,
                color = if (engine.degraded) AuroraColors.Warning else AuroraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusCapsule(
                text = engine.routeLabel,
                tone = if (engine.ready) StatusTone.Active else StatusTone.Warning,
            )
        }
        // 包内版本与构建 commit：验收时可从设置页直接复核安装包对应仓库提交
        Text(
            text = "小塔音乐 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）· commit ${BuildConfig.GIT_COMMIT}",
            style = AuroraType.caption,
            color = AuroraColors.TextTertiary,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (engine.degraded) {
            Spacer(Modifier.height(AuroraSpacing.xs))
            DegradedBanner(engine)
        }

        Spacer(Modifier.height(AuroraSpacing.xs))
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.md),
        ) {
            // ---------------- 左栏：音源账号 + 登录/退出 ----------------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
                ) {
                    Text(
                        text = "音源账号",
                        style = AuroraType.body,
                        color = AuroraColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onRefreshHealth, modifier = Modifier.height(38.dp)) {
                        Text(text = "刷新")
                    }
                    Button(
                        onClick = onRunDiagnostics,
                        modifier = Modifier.height(38.dp),
                        enabled = !diagnostics.running,
                    ) {
                        Text(text = if (diagnostics.running) "诊断中…" else "诊断")
                    }
                }

                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    LOGINABLE_SOURCES.forEach { source ->
                        val item = health.firstOrNull { it.source == source }
                        AccountRow(
                            source = source,
                            item = item,
                            expired = source in expiredSources,
                            onLogin = { qrDialogSource = source },
                            onLogout = { onLogout(source) },
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "游客接口（无需登录）",
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Source.online.filter { loginMethodOf(it) == LoginMethod.NONE }.forEach { source ->
                        val item = health.firstOrNull { it.source == source }
                        GuestOnlyRow(source = source, item = item)
                    }
                }
            }

            // ---------------- 右栏：引擎诊断 + 逐源诊断 ----------------
            Column(Modifier.weight(1.35f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "引擎诊断（diagnosticsJson）",
                        style = AuroraType.caption,
                        color = AuroraColors.TextTertiary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (engineDiagnostics.running) "读取中…" else "刷新",
                        style = AuroraType.caption,
                        color = if (engineDiagnostics.running) AuroraColors.TextDecoration else AuroraColors.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !engineDiagnostics.running, onClick = onRefreshEngineDiagnostics)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                val selfTestReport = engine.selfTest
                val engineText = buildString {
                    append("版本：").append(BuildConfig.VERSION_NAME).append("（").append(BuildConfig.VERSION_CODE).append("）")
                    append(" · commit ").append(BuildConfig.GIT_COMMIT).append('\n')
                    append("当前路由：").append(engine.routeLabel)
                    append("（").append(engine.status.route?.name ?: "未打开").append("）")
                    append(" · 模式 ").append(engine.status.routingMode.name).append('\n')
                    append("降级原因：").append(engine.degradedReason ?: "无").append('\n')
                    append("原厂 SDK：").append(
                        when (engine.status.factorySdkAvailable) {
                            true -> "可用"
                            false -> "不可用（平板/无 HMS 车控）"
                            null -> "未知"
                        },
                    ).append(" · 预设：").append(engine.activePresetId.ifEmpty { "—" }).append('\n')
                    append("自检：").append(
                        when {
                            selfTestReport == null -> "未自检"
                            selfTestReport.passed && selfTestReport.degraded -> "通过（降级）"
                            selfTestReport.passed -> "通过"
                            else -> "未通过"
                        },
                    ).append(" · 未写满/短写：").append(engine.status.underruns)
                        .append('/').append(engine.status.shortWrites).append("\n\n")
                    append(
                        engineDiagnostics.error
                            ?: engineDiagnostics.text.ifEmpty {
                                if (engineDiagnostics.running) "读取中…" else "点右上角「刷新」读取 engine.diagnosticsJson()"
                            },
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.50f))
                        .padding(AuroraSpacing.sm)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = engineText,
                        style = AuroraType.caption,
                        color = if (engineDiagnostics.error != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "音源诊断输出（逐源搜索 → 取流验证）",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(AuroraColors.Panel.copy(alpha = 0.50f))
                        .padding(AuroraSpacing.sm)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val nowMs = System.currentTimeMillis()
                    val sourceDiagText = buildString {
                        append("【音源健康（优先级顺序）】\n")
                        sourceManage.items.forEach { item ->
                            append("- ${item.source.label}：${item.healthLabel(nowMs)}")
                            append(" · 连续失败 ${item.consecutiveFailures} · 累计失败 ${item.totalFailures}")
                            item.lastError?.let { err ->
                                append(" · 最近错误[${item.lastErrorReason?.name ?: "-"}] ${err.take(80)}")
                            }
                            append('\n')
                            append("  能力：${item.capabilities.summary()}\n")
                        }
                        if (sourceManage.logs.isNotEmpty()) {
                            append("最近源日志（${sourceManage.logs.size}/20）：\n")
                            sourceManage.logs.asReversed().forEach { log ->
                                append("[${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(log.atMs))}] ")
                                append("${log.level.label} ${log.source?.label ?: "系统"}：${log.message}\n")
                            }
                        }
                        append('\n')
                        if (playbackDiagnostics.isNotEmpty()) {
                            append("播放诊断（ENDED→下一首 >5s）：\n")
                            playbackDiagnostics.forEach { append(it).append('\n') }
                            append('\n')
                        }
                        append(
                            diagnostics.error
                                ?: diagnostics.text.ifEmpty { "点「诊断」运行逐源搜索 + 取流，结果显示在这里。" },
                        )
                    }
                    Text(
                        text = sourceDiagText,
                        style = AuroraType.caption,
                        color = if (diagnostics.error != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "默认按游客可听的标准音质播放；遇到 VIP/高码率才会提示登录。扫码成功后会持久保存，重启不丢，只有主动退出登录才清除。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    qrDialogSource?.let { source ->
        QrLoginDialog(
            source = source,
            onCreateQr = onCreateQrLogin,
            onCheckQr = onCheckQrLogin,
            diagnostics = if (source == Source.QQ) qqLoginDiagnostics else emptyList(),
            onWebCookieLogin = onWebCookieLogin,
            onDismiss = { qrDialogSource = null },
        )
    }
}

@Composable
private fun AccountRow(
    source: Source,
    item: SourceHealth?,
    expired: Boolean,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    val loggedIn = item?.loggedIn == true
    val account = item?.account.orEmpty()
    val method = loginMethodOf(source)
    val isExpired = loggedIn && expired

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.72f))
            .padding(horizontal = AuroraSpacing.sm, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(text = source.label, style = AuroraType.title, color = AuroraColors.TextPrimary)
                    StatusCapsule(
                        text = when {
                            isExpired -> "登录态失效"
                            loggedIn -> "已登录"
                            else -> "游客"
                        },
                        tone = when {
                            isExpired -> StatusTone.Warning
                            loggedIn -> StatusTone.Active
                            else -> StatusTone.Neutral
                        },
                    )
                }
                Text(
                    text = when {
                        isExpired -> (if (account.isNotBlank()) "$account · " else "") + "登录态可能已失效，请重新登录"
                        loggedIn -> account.ifBlank { "已登录（账号信息未返回）" }
                        else -> "$GUEST_TRIAL_LABEL · ${method.label}"
                    },
                    style = AuroraType.caption,
                    color = when {
                        isExpired -> AuroraColors.Warning
                        loggedIn -> AuroraColors.TextSecondary
                        else -> AuroraColors.TextTertiary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loggedIn) {
                if (isExpired) {
                    Text(
                        text = "重新登录",
                        style = AuroraType.caption,
                        color = AuroraColors.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onLogin)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Button(
                    onClick = onLogout,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text(text = "退出登录", style = AuroraType.caption)
                }
            } else {
                Button(
                    onClick = onLogin,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text(text = if (isExpired) "重新登录" else method.label, style = AuroraType.caption)
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun GuestOnlyRow(source: Source, item: SourceHealth?) {
    val loggedIn = item?.loggedIn == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Panel.copy(alpha = 0.45f))
            .padding(horizontal = AuroraSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = source.label,
            style = AuroraType.caption,
            color = AuroraColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        StatusCapsule(
            text = if (loggedIn) "已登录" else "游客接口",
            tone = if (loggedIn) StatusTone.Active else StatusTone.Neutral,
            showDot = loggedIn,
        )
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun QrLoginDialog(
    source: Source,
    onCreateQr: suspend (Source) -> Result<QrLoginKey>,
    onCheckQr: suspend (Source, String) -> QrLoginState,
    diagnostics: List<String>,
    onWebCookieLogin: suspend (String) -> CookieLoginOutcome,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf<QrLoginKey?>(null) }
    var status by remember { mutableStateOf<QrLoginState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var showDiag by remember { mutableStateOf(false) }
    var showWebLogin by remember { mutableStateOf(false) }

    if (showWebLogin) {
        QqWebLoginDialog(
            onWebCookieLogin = onWebCookieLogin,
            onClose = { showWebLogin = false },
            onSuccess = {
                showWebLogin = false
                onDismiss()
            },
        )
        return
    }

    LaunchedEffect(source, attempt) {
        loading = true
        key = null
        status = null
        error = null
        showDiag = false
        onCreateQr(source)
            .onSuccess {
                key = it
                status = QrLoginState.Waiting
                loading = false
            }
            .onFailure {
                error = it.message ?: it.javaClass.simpleName
                loading = false
            }
    }

    val currentKey = key
    LaunchedEffect(currentKey) {
        if (currentKey == null) return@LaunchedEffect
        while (isActive) {
            delay(2000L)
            val st = onCheckQr(source, currentKey.key)
            status = st
            if (st is QrLoginState.Success) {
                delay(500L)
                onDismiss()
                break
            }
            if (st is QrLoginState.Expired || st is QrLoginState.Failed) break
        }
    }

    // QQ: ptqrshow 返回 PNG 原图直接展示（不走 zxing）；其他源仍用 content 编码二维码
    val directBitmap = remember(currentKey?.key, currentKey?.pngBytes?.contentHashCode()) {
        currentKey?.pngBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val encodedBitmap = remember(currentKey?.content, directBitmap) {
        if (directBitmap != null) null else currentKey?.content?.takeIf { it.isNotBlank() }?.let { content ->
            runCatching { QrCodeEncoder.encodeBitmap(content, 480) }.getOrNull()
        }
    }
    val bitmap = directBitmap ?: encodedBitmap

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "${source.label} · 扫码登录", style = AuroraType.title) },
        text = {
            Column(
                modifier = Modifier.width(if (source == Source.QQ) 420.dp else 320.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    loading -> {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (source == Source.QQ) "正在向 QQ 登录网关申请二维码…" else "正在向套件申请二维码…",
                            style = AuroraType.caption,
                            color = AuroraColors.TextSecondary,
                        )
                    }

                    error != null -> Text(
                        text = "获取二维码失败：$error",
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                        textAlign = TextAlign.Center,
                    )

                    bitmap != null -> Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "${source.label}登录二维码",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    else -> Text(
                        text = "二维码生成失败，请点「刷新二维码」重试",
                        style = AuroraType.caption,
                        color = AuroraColors.Warning,
                    )
                }
                Spacer(Modifier.height(8.dp))
                val (statusText, statusColor) = when (val s = status) {
                    null -> "准备中…" to AuroraColors.TextSecondary
                    QrLoginState.Waiting ->
                        if (source == Source.QQ) "等待扫码（用手机 QQ 扫一扫，每 2 秒自动查询）" to AuroraColors.TextSecondary
                        else "等待扫码（每 2 秒自动查询一次）" to AuroraColors.TextSecondary
                    QrLoginState.Scanned -> "已扫码，请在手机上确认登录" to AuroraColors.Accent
                    QrLoginState.Confirmed -> "已确认，正在保存登录态…" to AuroraColors.Accent
                    QrLoginState.Expired -> "二维码已过期，请点「刷新二维码」" to AuroraColors.Warning
                    is QrLoginState.Success -> "登录成功：${s.nickname}（登录态已保存，重启不丢）" to AuroraColors.Accent
                    is QrLoginState.Failed -> "登录失败：${s.message}" to AuroraColors.Warning
                }
                Text(
                    text = statusText,
                    style = AuroraType.caption,
                    color = statusColor,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (source == Source.QQ) {
                        "用手机 QQ 扫码并在手机上确认；二维码约 120 秒有效，只在内存展示，不保存密码；成功后登录态写入本机私有存储，只有主动退出登录才清除。"
                    } else {
                        "用${source.label} App 扫一扫。二维码为一次性登录 key，只在内存展示，不保存密码；成功后 Cookie / token 写入本机私有存储。"
                    },
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                    textAlign = TextAlign.Center,
                )

                if (source == Source.QQ) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (error != null || status is QrLoginState.Failed) {
                            "原生扫码失败/返回 403？点此改用网页扫码（WebView 兜底）"
                        } else {
                            "原生扫码被风控或显示异常？改用网页扫码（WebView 兜底）"
                        },
                        style = AuroraType.caption,
                        color = AuroraColors.Accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showWebLogin = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )

                    if (diagnostics.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (showDiag) "收起诊断 ▲" else "展开诊断（${diagnostics.size} 条：状态码 / errcode / 域名 / 时间 / Cookie 名）▼",
                            style = AuroraType.caption,
                            color = AuroraColors.TextTertiary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showDiag = !showDiag }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                        if (showDiag) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 140.dp)
                                    .clip(RoundedCornerShape(AuroraRadius.input))
                                    .background(AuroraColors.Deepest.copy(alpha = 0.55f))
                                    .padding(8.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Text(
                                    text = diagnostics.joinToString("\n"),
                                    style = AuroraType.caption,
                                    color = AuroraColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { attempt++ }) { Text(text = "刷新二维码") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "关闭") }
        },
    )
}

/**
 * QQ 音乐 WebView 扫码兜底：
 * 加载官方 QQ 互联 xlogin（style=33 显示二维码），用户在网页里用手机 QQ 扫码确认；
 * 登录成功后页面跳 y.qq.com/portal/wx_redirect.html 换票并写 Cookie，本组件轮询系统 CookieManager
 * 自动捕获 qm_keyst / qqmusic_key + uin（无需任何手输），交给内部 loginWithCookie 持久化。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun QqWebLoginDialog(
    onWebCookieLogin: suspend (String) -> CookieLoginOutcome,
    onClose: () -> Unit,
    onSuccess: () -> Unit,
) {
    val loginUrl = remember { QqPtlogin.webLoginUrl() }
    var status by remember { mutableStateOf("正在打开 QQ 音乐网页登录…") }
    var error by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var lastTriedRaw by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(loginUrl) {
        while (isActive) {
            delay(700L)
            if (capturing) continue
            val cm = CookieManager.getInstance()
            val merged = LinkedHashMap<String, String>()
            listOf(
                "https://y.qq.com/",
                "https://u.y.qq.com/",
                "https://graph.qq.com/",
                "https://xui.ptlogin2.qq.com/",
            ).forEach { url ->
                val raw = runCatching { cm.getCookie(url) }.getOrNull().orEmpty()
                raw.split(';').forEach { seg ->
                    val i = seg.indexOf('=')
                    if (i > 0) {
                        val k = seg.substring(0, i).trim()
                        val v = seg.substring(i + 1).trim()
                        if (k.isNotEmpty() && v.isNotEmpty() && !merged.containsKey(k)) merged[k] = v
                    }
                }
            }
            val hasToken = !merged["qm_keyst"].isNullOrBlank() || !merged["qqmusic_key"].isNullOrBlank()
            val hasUin = listOf("uin", "qqmusic_uin", "p_uin", "wxuin", "musicid").any { !merged[it].isNullOrBlank() }
            if (!hasToken || !hasUin) continue
            val rawCookie = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
            if (rawCookie == lastTriedRaw) continue
            lastTriedRaw = rawCookie
            capturing = true
            status = "已捕获登录态（${merged.keys.filter { it in setOf("qm_keyst", "qqmusic_key", "uin", "qqmusic_uin") }.joinToString("/")}），正在保存…"
            val outcome = onWebCookieLogin(rawCookie)
            if (outcome.ok) {
                error = null
                status = "登录成功：${outcome.account}。登录态已持久保存，重启不丢"
                runCatching { cm.flush() }
                delay(400L)
                onSuccess()
            } else {
                error = outcome.error ?: "登录态保存失败"
                status = "已捕获网页 Cookie，但保存失败"
                capturing = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
            // WebView 销毁后清掉网页会话，避免残留 Cookie 影响下一次扫码（不触碰已持久化登录态）
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = "QQ 音乐 · 网页扫码登录（兜底）", style = AuroraType.title) },
        text = {
            Column(modifier = Modifier.width(520.dp)) {
                Text(
                    text = "手机 QQ 扫码并在手机上确认，网页会自动跳转并写入登录态；由系统 CookieManager 自动捕获，无需手动复制 Cookie。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(330.dp)
                        .clip(RoundedCornerShape(AuroraRadius.input))
                        .background(Color.White),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.userAgentString = QqPtlogin.UA
                                runCatching { CookieManager.getInstance().setAcceptCookie(true) }
                                runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        runCatching { CookieManager.getInstance().flush() }
                                        if (error == null) status = "网页加载完成：请在页面中扫码并在手机上确认"
                                    }
                                }
                                loadUrl(loginUrl)
                                webViewRef = this
                            }
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = status,
                    style = AuroraType.caption,
                    color = if (error != null) AuroraColors.Warning else AuroraColors.Accent,
                )
                error?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(text = "失败：$it", style = AuroraType.caption, color = AuroraColors.Warning)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(text = "关闭") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(text = "取消") }
        },
    )
}

@Composable
private fun DegradedBanner(engine: EngineUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(AuroraRadius.input))
            .background(AuroraColors.Warning.copy(alpha = 0.10f))
            .border(1.dp, AuroraColors.Warning.copy(alpha = 0.35f), RoundedCornerShape(AuroraRadius.input))
            .padding(horizontal = AuroraSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AuroraSpacing.xs),
    ) {
        StatusCapsule(
            text = "degraded",
            tone = StatusTone.Warning,
            showDot = false,
        )
        Text(
            text = "${engine.degradedLabel} · 降级原因：${engine.degradedReason ?: "未提供"}",
            style = AuroraType.caption,
            color = AuroraColors.Warning,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
