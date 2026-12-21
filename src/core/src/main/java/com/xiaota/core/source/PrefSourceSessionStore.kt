package com.xiaota.core.source

import android.content.Context
import com.aurora06.source.SourceSessionStore

/**
 * 音源会话落盘：Cookie / token 只存 SharedPreferences（MODE_PRIVATE），不写日志。
 * 接入说明里的参考实现，键名前缀由各音源自己管理（ne.cookie.* / qq.* / kg.*）。
 */
class PrefSourceSessionStore(context: Context) : SourceSessionStore {
    private val prefs = context.getSharedPreferences("aurora_source_kit", Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String) {
        // 同步落盘：扫码/授权成功后立刻被杀进程也不能丢登录态（apply 异步写盘存在窗口）
        prefs.edit().putString(key, value).commit()
    }

    override fun remove(key: String) {
        // 仅用户主动退出登录 / 一键清除走 remove，同样同步落盘
        prefs.edit().remove(key).commit()
    }

    override fun keys(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }
}
