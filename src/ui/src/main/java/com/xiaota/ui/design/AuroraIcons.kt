package com.xiaota.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 自绘图标：24×24 viewport，纯几何路径，不依赖 material-icons-extended，
 * 也不拷贝第三方图标资源。填充色固定为黑，实际着色由 Icon(tint) 决定。
 */
object AuroraIcons {

    val Play: ImageVector by lazy {
        icon("AuroraPlay") {
            moveTo(8f, 5f)
            lineTo(19f, 12f)
            lineTo(8f, 19f)
            close()
        }
    }

    val Pause: ImageVector by lazy {
        icon("AuroraPause") {
            rect(7f, 5f, 10f, 19f)
            rect(14f, 5f, 17f, 19f)
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("AuroraSkipNext") {
            moveTo(6f, 5f)
            lineTo(16f, 12f)
            lineTo(6f, 19f)
            close()
            rect(17f, 5f, 19f, 19f)
        }
    }

    val SkipPrevious: ImageVector by lazy {
        icon("AuroraSkipPrevious") {
            rect(5f, 5f, 7f, 19f)
            moveTo(18f, 5f)
            lineTo(8f, 12f)
            lineTo(18f, 19f)
            close()
        }
    }

    /** 资料库：2×2 封面格。 */
    val Library: ImageVector by lazy {
        icon("AuroraLibrary") {
            rect(4f, 4f, 10.5f, 10.5f)
            rect(13.5f, 4f, 20f, 10.5f)
            rect(4f, 13.5f, 10.5f, 20f)
            rect(13.5f, 13.5f, 20f, 20f)
        }
    }

    /** 调音：三根纵向推子（区别于设置页的横向滑杆）。 */
    val Tuning: ImageVector by lazy {
        icon("AuroraTuning") {
            rect(5.5f, 4f, 7.5f, 20f)
            rect(11f, 4f, 13f, 20f)
            rect(16.5f, 4f, 18.5f, 20f)
        }
    }

    /** 音源管理：三层堆叠（三源列表 / 会话管理）。 */
    val Sources: ImageVector by lazy {
        icon("AuroraSources") {
            rect(4f, 5f, 20f, 7.4f)
            rect(4f, 10.8f, 20f, 13.2f)
            rect(4f, 16.6f, 20f, 19f)
        }
    }

    /** 导入：向下箭头 + 托盘。 */
    val Import: ImageVector by lazy {
        icon("AuroraImport") {
            moveTo(11f, 3f)
            lineTo(13f, 3f)
            lineTo(13f, 12.4f)
            lineTo(16.2f, 12.4f)
            lineTo(12f, 17f)
            lineTo(7.8f, 12.4f)
            lineTo(11f, 12.4f)
            close()
            rect(4f, 19f, 20f, 21f)
        }
    }

    /** 清除：垃圾桶。 */
    val Clear: ImageVector by lazy {
        icon("AuroraClear") {
            rect(9f, 3f, 15f, 4.6f)
            rect(4f, 5.4f, 20f, 7f)
            rect(6.4f, 8.2f, 8.3f, 19.4f)
            rect(15.7f, 8.2f, 17.6f, 19.4f)
            rect(6.4f, 18f, 17.6f, 20.2f)
            rect(11.1f, 9.6f, 12.9f, 16.6f)
        }
    }

    val Plus: ImageVector by lazy {
        icon("AuroraPlus") {
            rect(11f, 4f, 13f, 20f)
            rect(4f, 11f, 20f, 13f)
        }
    }

    val Remove: ImageVector by lazy {
        icon("AuroraRemove") {
            rect(4f, 11f, 20f, 13f)
        }
    }

    /** 设置：三条横向滑杆 + 滑钮。 */
    val Settings: ImageVector by lazy {
        icon("AuroraSettings") {
            rect(3.5f, 6.5f, 20.5f, 8.1f)
            rect(14f, 4.4f, 17.2f, 10.2f)
            rect(3.5f, 11.2f, 20.5f, 12.8f)
            rect(7f, 9.1f, 10.2f, 14.9f)
            rect(3.5f, 15.9f, 20.5f, 17.5f)
            rect(15.5f, 13.8f, 18.7f, 19.6f)
        }
    }
}

private fun icon(name: String, pathBuilder: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
            pathBuilder = pathBuilder,
        )
    }.build()

private fun PathBuilder.rect(left: Float, top: Float, right: Float, bottom: Float) {
    moveTo(left, top)
    lineTo(right, top)
    lineTo(right, bottom)
    lineTo(left, bottom)
    close()
}
