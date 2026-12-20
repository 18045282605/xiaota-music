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
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun keys(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }
}
