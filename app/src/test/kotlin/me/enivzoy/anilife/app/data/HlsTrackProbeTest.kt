package me.enivzoy.anilife.app.data

import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HlsTrackProbeTest {
    // Single-program MPEG-TS fixtures, including intact section CRCs. The MPEG-2 and AAC
    // tables come from FFmpeg's color and anullsrc generators.
    private val pat = packet("4740001000", "00b00d0001c100000001f0002ab104b2")
    private val avc = pmt("02b0120001c10000e100f0001be100f00015bd4d56")
    private val aac = pmt("02b0170001c10000e100f00002e100f0000fe101f000975787d0")

    @Test fun identifiesCurrentSingleVideoPrograms() {
        val video = packet("47410010", "000001e0")
        val sdt = packet("47401110", "00")
        val mpeg2 = pmt("02b0120001c10000e100f00002e100f0009e8b23d1")
        val hevc = pmt("02b0120001c10000e100f00024e100f0002f006ee7")
        for (map in listOf(mpeg2, avc, hevc)) {
            assertTrue(confirmedVideoOnlyTs(sdt + pat + map + video + pat + map))
        }
        val adaptation = packet("47500030010000", "02b0120001c10000e100f0001be100f00015bd4d56")
        assertTrue(confirmedVideoOnlyTs(pat + adaptation + video))
    }

    @Test fun audioPrivateDataAndUnknownTypesAlwaysKeepTheTransferRunning() {
        val ac3 = pmt("02b01d0001c10000e100f00002e100f00081e101f006050441432d336a626f2f")
        val privateData = pmt("02b0170001c10000e100f0001be100f00006e101f00027a0d910")
        val unknown = pmt("02b0120001c10000e100f000ffe100f0003d72ca98")
        for (map in listOf(aac, ac3, privateData, unknown)) {
            assertFalse(confirmedVideoOnlyTs(pat + map))
            assertFalse(confirmedVideoOnlyTs(pat + avc + pat + map))
        }
    }

    @Test fun rejectsAmbiguousAndInconsistentTables() {
        val multiple = packet("4740001000", "00b0110001c100000001f0000002f00120827a4d")
        assertFalse(confirmedVideoOnlyTs(multiple + avc))
        val notCurrent = pmt("02b0120001c00000e100f0001be100f000124bae50")
        val wrongProgram = pmt("02b0120002c10000e100f0001be100f0002890aaee")
        val badLength = pmt("02b0120001c10000e100f0081be100f000ccfd2696")
        val multiSection = pmt("02b0120001c10001e100f0001be100f000952ded31")
        for (map in listOf(notCurrent, wrongProgram, badLength, multiSection)) {
            assertFalse(confirmedVideoOnlyTs(pat + map))
        }
        assertFalse(confirmedVideoOnlyTs(pat + avc + packet("47410110", "000001c0")))
    }

    @Test fun incompleteCorruptScrambledAndNonTsSamplesAreInconclusive() {
        val sample = pat + avc
        for (length in sample.indices) assertFalse(confirmedVideoOnlyTs(sample.copyOf(length)))
        for (offset in listOf(0, 16, 188 + 20)) {
            assertFalse(confirmedVideoOnlyTs(sample.clone().apply { this[offset] = 0x55 }))
        }
        for (header in listOf("47500090", "47500030ff", "47500010ff", "47d00010")) {
            assertFalse(confirmedVideoOnlyTs(pat + packet(header, "")))
        }
        assertFalse(confirmedVideoOnlyTs(ByteArray(64 * 1024)))
    }

    private fun pmt(section: String) = packet("4750001000", section)

    private fun packet(header: String, section: String): ByteArray =
        HexFormat.of().parseHex(header + section).copyInto(ByteArray(188) { -1 })
}
