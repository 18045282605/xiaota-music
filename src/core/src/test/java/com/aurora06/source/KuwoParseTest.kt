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
}
