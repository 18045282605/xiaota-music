package com.xiaota.core.tuning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StubMeasurementParserTest {
    private val parser = StubMeasurementParser()

    @Test fun csvPreviewCountsRowsColumnsAndFrequencyColumns() {
        val header = "ch,name,tau_ms," + (1..31).joinToString(",") { "${it * 20}Hz" }
        val rows = (0 until 12).joinToString("\n") { ch ->
            "ch$ch,FL,0.0," + (1..31).joinToString(",") { "0.0" }
        }
        val result = parser.parse(MeasurementFile("ch12_baseline_full.csv", "\uFEFF$header\n$rows"))
        val preview = assertIs<MeasurementParseResult.Preview>(result).preview
        assertEquals(MeasurementFormat.CSV, preview.format)
        assertEquals(13, preview.lineCount)
        assertEquals(34, preview.columnCount)
        assertEquals(31, preview.freqBandCount)
        assertEquals(12, preview.channelLikeCount)
        assertTrue(preview.summary.contains("12 数据行"))
        assertTrue(preview.summary.contains("31 个频点列"))
    }

    @Test fun sparseSubsetWarnsAboutTenBands() {
        val header = "ch,name,drift_ppm," + (1..10).joinToString(",") { "${it * 100}Hz" }
        val rows = (0 until 12).joinToString("\n") { "ch$it,FL,0," + (1..10).joinToString(",") { "0.1" } }
        val result = parser.parse(MeasurementFile("ch12_baseline_subset.csv", "$header\n$rows"))
        val preview = assertIs<MeasurementParseResult.Preview>(result).preview
        assertEquals(10, preview.freqBandCount)
        assertTrue(preview.issues.any { it.contains("稀疏子集") })
    }

    @Test fun longTableLegacySplNameIsFlagged() {
        val csv = "seat,channel,logical,freq_hz,spl_db,note\n" +
            "center,ch0,FL,20,0.1,provisional\n" +
            "center,ch0,FL,25,0.2,provisional"
        val result = parser.parse(MeasurementFile("channel_frequency_response.csv", csv))
        val preview = assertIs<MeasurementParseResult.Preview>(result).preview
        assertEquals(MeasurementFormat.CSV, preview.format)
        assertEquals(2, preview.channelLikeCount)
        assertTrue(preview.issues.any { it.contains("spl_db") })
    }

    @Test fun jsonPreviewReadsKeysAndBandCountWithoutTypedIngest() {
        val json = """
            {"run_id":"20261220-R597","provisional":true,"cents":[20,25,31.5],"db":[0.1,0.2,0.3]}
        """.trimIndent()
        val result = parser.parse(MeasurementFile("meta.json", json))
        val preview = assertIs<MeasurementParseResult.Preview>(result).preview
        assertEquals(MeasurementFormat.JSON, preview.format)
        assertEquals(3, preview.freqBandCount)
        assertTrue(preview.provisional)
        assertTrue(preview.issues.any { it.contains("provisional") })
        assertTrue(preview.summary.contains("top") || preview.summary.contains("顶层"))
    }

    @Test fun malformedJsonAndEmptyInputFail() {
        assertIs<MeasurementParseResult.Failed>(parser.parse(MeasurementFile("bad.json", "{not json")))
        assertIs<MeasurementParseResult.Failed>(parser.parse(MeasurementFile("empty.csv", "   \n")))
        assertIs<MeasurementParseResult.Failed>(parser.parse(MeasurementFile("one.csv", "a,b")))
    }
}
