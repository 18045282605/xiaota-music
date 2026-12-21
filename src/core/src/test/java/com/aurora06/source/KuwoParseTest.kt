package com.aurora06.source

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KuwoParseTest {

    @Test
    fun parsesSingleQuotedKuwoPayloadWithEntities() {
        val raw = """{'ARTISTPIC':'','HIT':'12','abslist':[{'MUSICRID':'MUSIC_51685512','NAME':'晴天 &nbsp;Live','ARTIST':'周杰伦','ALBUM':'叶惠美','DURATION':'269','web_albumpic_short':'120/53/xx.jpg'}, {'MUSICRID':'MUSIC_2','NAME':'It\'s me \"quoted\"','ARTIST':'A&B','ALBUM':'','DURATION':'10'}]}"""
        val o = parseSingleQuotedObject(raw, "测试")
        val list = o.arr("abslist")!!
        assertEquals(2, list.size)
        val first = list[0].obj()!!
        assertEquals("MUSIC_51685512", first.str("MUSICRID"))
        assertEquals("晴天 &nbsp;Live", first.str("NAME"))
        assertEquals("晴天  Live", decodeEntities(first.str("NAME")!!))
        val second = list[1].obj()!!
        assertEquals("It's me \"quoted\"", second.str("NAME"))
    }

    @Test
    fun invalidPayloadThrowsInsteadOfSilentlyEmpty() {
        assertFailsWith<SourceException> { parseSingleQuotedObject("<html>403</html>", "测试") }
    }

    @Test
    fun unescapesDoublyEscapedUnicodeInKuwoPayload() {
        // 酷我 r.s 对 & / < 双重转义，JSON 解析后仍残留 \u0026 / \u003c
        val raw = """{'abslist':[{'MUSICRID':'MUSIC_7','NAME':'Love\\u0026Peace\\u003c3','ARTIST':'A\\u0026B','ALBUM':'X\\u003cY','DURATION':'10'}]}"""
        val row = parseSingleQuotedObject(raw, "测试").arr("abslist")!!.first().obj()!!
        assertEquals("Love&Peace<3", row.str("NAME"))
        assertEquals("A&B", row.str("ARTIST"))
        assertEquals("X<Y", row.str("ALBUM"))
        // 走统一 decodeEntities 后同样不应残留转义串
        assertEquals("Love&Peace<3", decodeEntities(row.str("NAME")!!))
    }

    @Test
    fun decodeUnicodeEscapesAndEntitiesWorksTogether() {
        assertEquals("A&B<C", decodeUnicodeEscapes("A\\u0026B\\u003cC"))
        assertEquals("A&B<C", decodeUnicodeEscapes("A\\\\u0026B\\\\u003cC"))
        assertEquals("Love  Peace", decodeEntities("Love&nbsp;\\u0026nbsp;Peace"))
        assertEquals("A&B", decodeEntities("A&amp;B"))
        assertEquals("A&B", decodeEntities("A\\u0026B"))
    }
}
