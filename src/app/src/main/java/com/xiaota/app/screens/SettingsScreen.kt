package com.xiaota.app.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aurora06.source.QrLoginKey
import com.aurora06.source.QrLoginState
import com.aurora06.source.Source
import com.aurora06.source.SourceHealth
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
import com.xiaota.ui.components.StatusCapsule
import com.xiaota.ui.components.StatusTone
import com.xiaota.ui.design.AuroraColors
import com.xiaota.ui.design.AuroraRadius
import com.xiaota.ui.design.AuroraSpacing
import com.xiaota.ui.design.AuroraType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 设置页 = 引擎状态（路由 / degraded / diagnosticsJson）+ 音源账号登录（QQ / 网易云 / 酷狗）
 * + 逐源诊断。
 *
 * 登录方式严格按套件实际能力：网易云 / 酷狗 用套件 QrLogin（二维码 + 2 秒轮询，成功自动落盘 Cookie/token）；
 * QQ 音乐网页授权扫码经评估受 QQ Connect 风控限制（轮询 403、回调不保证下发 qm_keyst）且无法在真机验证，
 * 本轮不放 WebView/假扫码入口；QQ 继续走真实 Cookie 导入并校验落盘，弹窗内给出获取 Cookie 的步骤。
 * 未登录统一标「游客 / 试听 30s」；已保存登录态但被取流/搜索判失效时显示「登录态失效」并可重新登录。
 */
@Composable
fun SettingsScreen(
    health: List<SourceHealth>,
    diagnostics: DiagnosticsUiState,
    engine: EngineUiState,
    onRefreshHealth: () -> Unit,
    onRunDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    engineDiagnostics: EngineDiagnosticsUiState = EngineDiagnosticsUiState(),
    onRefreshEngineDiagnostics: () -> Unit = {},
    expiredSources: Set<Source> = emptySet(),
    onCreateQrLogin: suspend (Source) -> Result<QrLoginKey> = {
        Result.failure(IllegalStateException("扫码登录未接入"))
    },
    onCheckQrLogin: suspend (Source, String) -> QrLoginState = { _, _ ->
        QrLoginState.Failed("扫码登录未接入")
    },
    onCookieLogin: suspend (Source, String) -> CookieLoginOutcome = { _, _ ->
        CookieLoginOutcome(false, error = "Cookie 导入未接入")
    },
    onLogout: (Source) -> Unit = {},
) {
    var qrDialogSource by remember { mutableStateOf<Source?>(null) }
    var cookieDialogSource by remember { mutableStateOf<Source?>(null) }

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
                            onLogin = {
                                if (loginMethodOf(source) == LoginMethod.COOKIE) {
                                    cookieDialogSource = source
                                } else {
                                    qrDialogSource = source
                                }
                            },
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
                    Text(
                        text = diagnostics.error
                            ?: diagnostics.text.ifEmpty { "点「诊断」运行逐源搜索 + 取流，结果显示在这里。" },
                        style = AuroraType.caption,
                        color = if (diagnostics.error != null) AuroraColors.Warning else AuroraColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "未见登录的音源按「游客 / 试听 30s」播放（低码率/试听）；扫码或导入后会自动重搜并尝试按新权限重取当前曲目。",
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
            onDismiss = { qrDialogSource = null },
        )
    }
    cookieDialogSource?.let { source ->
        CookieLoginDialog(
            source = source,
            onCookieLogin = onCookieLogin,
            onDismiss = { cookieDialogSource = null },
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
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf<QrLoginKey?>(null) }
    var status by remember { mutableStateOf<QrLoginState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(source, attempt) {
        loading = true
        key = null
        status = null
        error = null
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

    val bitmap = remember(currentKey?.content) {
        currentKey?.content?.let { content ->
            runCatching { QrCodeEncoder.encodeBitmap(content, 480) }.getOrNull()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "${source.label} · 扫码登录", style = AuroraType.title) },
        text = {
            Column(
                modifier = Modifier.width(320.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    loading -> {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(text = "正在向套件申请二维码…", style = AuroraType.caption, color = AuroraColors.TextSecondary)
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
                    QrLoginState.Waiting -> "等待扫码（每 2 秒自动查询一次）" to AuroraColors.TextSecondary
                    QrLoginState.Scanned -> "已扫码，请在手机上确认登录" to AuroraColors.Accent
                    QrLoginState.Confirmed -> "已确认，正在保存登录态…" to AuroraColors.Accent
                    QrLoginState.Expired -> "二维码已过期，请点「刷新二维码」" to AuroraColors.Warning
                    is QrLoginState.Success -> "登录成功：${s.nickname}" to AuroraColors.Accent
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
                    text = "用${source.label} App 扫一扫。二维码为一次性登录 key，只在内存展示，不保存密码；成功后 Cookie / token 写入本机私有存储。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                    textAlign = TextAlign.Center,
                )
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

@Composable
private fun CookieLoginDialog(
    source: Source,
    onCookieLogin: suspend (Source, String) -> CookieLoginOutcome,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(text = "${source.label} · Cookie 导入登录", style = AuroraType.title) },
        text = {
            Column(modifier = Modifier.width(440.dp)) {
                Text(
                    text = "QQ 音乐网页扫码登录（WebView 抓 Cookie）经实测受 QQ Connect 风控限制（轮询接口返回 403，需真实扫码与风控 JS，网页回调也不保证下发 qm_keyst），本版不放无法验证的扫码入口；请用下方 Cookie 导入（真实校验 loginWithCookie）。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth().height(112.dp),
                    enabled = !busy,
                    placeholder = { Text(text = "uin=o123456; qm_keyst=...; musicid=...", style = AuroraType.caption) },
                    textStyle = AuroraType.caption,
                )
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(text = it, style = AuroraType.caption, color = AuroraColors.Warning)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "获取 Cookie（电脑浏览器）：① 打开 https://y.qq.com 并登录 QQ 音乐账号；② 按 F12 → Network/网络 → 刷新页面 → 点任意一条 y.qq.com 请求 → 从 Request Headers 复制整段 Cookie（或 Application → Cookies → https://y.qq.com 逐个复制）；③ 至少粘贴 uin 与 qm_keyst（或 qqmusic_key），格式 k=v; k=v; ...，可选 musicid / p_skey / tmeLoginType。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextDecoration,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "仅写入本机 SharedPreferences，不写日志；导入成功后会重新搜索并按新权限重取当前曲目；之后若取流仍失败，播放页会显示具体原因（VIP / DRM / 地区 / 版权）。",
                    style = AuroraType.caption,
                    color = AuroraColors.TextTertiary,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val r = onCookieLogin(source, text)
                        busy = false
                        if (r.ok) onDismiss() else error = r.error ?: "Cookie 无效"
                    }
                },
            ) {
                Text(text = if (busy) "验证中…" else "导入并登录")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(text = "取消") }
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
