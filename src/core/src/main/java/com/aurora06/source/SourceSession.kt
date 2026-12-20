package com.aurora06.source

/**
 * 轻量会话存储接口：只需要把字符串按 key 存起来即可。
 * 云屿侧用 SharedPreferences 实现（all.keys 过滤前缀 + getString/putString/remove），
 * AURORA 侧可用 DataStore 或普通文件实现；测试用 MemorySessionStore。
 */
interface SourceSessionStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(prefix: String = ""): List<String>
}

class MemorySessionStore(initial: Map<String, String> = emptyMap()) : SourceSessionStore {
    private val map = LinkedHashMap<String, String>(initial)
    @Synchronized override fun get(key: String): String? = map[key]
    @Synchronized override fun put(key: String, value: String) { map[key] = value }
    @Synchronized override fun remove(key: String) { map.remove(key) }
    @Synchronized override fun keys(prefix: String): List<String> = map.keys.filter { it.startsWith(prefix) }

    fun snapshot(): Map<String, String> = synchronized(map) { LinkedHashMap(map) }
}
