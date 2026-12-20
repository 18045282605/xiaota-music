package com.xiaota.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.xiaota.app.shell.AuroraShell
import com.xiaota.ui.design.AuroraTheme

/**
 * 车机唯一 Activity：横屏由清单锁定，内容全部在 Compose 内。
 * 系统栏透明并 edge-to-edge，实际安全区由 WindowInsets 兜住（状态栏 128 px / 导航栏 128 px）。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            AuroraTheme {
                AuroraShell()
            }
        }
    }
}
