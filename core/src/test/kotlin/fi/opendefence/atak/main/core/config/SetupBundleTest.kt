package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SetupBundleTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc

    private fun setup(
        version: Long,
        name: String = "1K",
    ) = Setup(Orbat.parse("k|$name|$company|"), emptyMap(), SetupMeta(version, 100, "OMEGA", "ab12cd34"))

    // A zip as TAK's tool download packs it: each file of the profile as file<N>/<name>.
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun file(
        n: Int,
        setup: Setup,
    ) = "file$n/odmain-setup.txt" to setup.format().toByteArray()

    @Test
    fun `the newest setup in the download is the one every phone takes`() {
        val picked = SetupBundle.pick(zip(file(0, setup(14)), file(1, setup(15)), file(2, setup(13))))
        assertEquals(Download(setup(15), 0), picked)
        val tie = listOf(setup(15, "2K"), setup(15)).maxWith(SetupInbox.ORDER)
        assertEquals(tie, SetupBundle.pick(zip(file(0, setup(15, "2K")), file(1, setup(15))))?.setup, "a tie")
        assertEquals(tie, SetupBundle.pick(zip(file(0, setup(15)), file(1, setup(15, "2K"))))?.setup, "in either order")
        assertEquals(Download(null, 0), SetupBundle.pick(zip()), "nothing published")
        assertEquals(Download(null, 0), SetupBundle.pick("not a zip".toByteArray()))
    }

    @Test
    fun `files that are not ODMain's setup are skipped, and unreadable ones counted`() {
        val noMeta = Setup(setup(1).orbat, emptyMap(), null)
        val picked =
            SetupBundle.pick(
                zip(
                    "file0/other.txt" to "x".toByteArray(),
                    "odmain-setup.txt" to setup(20).format().toByteArray(), // not where TAK puts it
                    "file1/odmain-setup.txt/" to ByteArray(0),
                    file(2, setup(7)),
                    "file3/odmain-setup.txt" to setup(9).format().replace("1K", "2K").toByteArray(), // a wrong checksum
                    file(4, noMeta),
                    "file5/odmain-setup.txt" to byteArrayOf(0x4a, 0xe4.toByte()), // not UTF-8
                ),
            )
        assertEquals(Download(setup(7), 3), picked)
    }

    @Test
    fun `a download over a cap is refused whole`() {
        val big = ByteArray(OwnProfile.MAX_SETUP + 1)
        assertNull(SetupBundle.pick(zip(file(0, setup(1)), "file1/other.bin" to big)), "an entry over the cap, even skipped")
        val many = (0..OwnProfile.MAX_ENTRIES).map { file(it, setup(it.toLong())) }.toTypedArray()
        assertNull(SetupBundle.pick(zip(*many)), "too many entries")
        assertEquals(setup(16), SetupBundle.pick(zip(*many.drop(1).toTypedArray()))?.setup, "as many as allowed")
        val nine = (0 until 9).map { "file$it/other.bin" to ByteArray(OwnProfile.MAX_SETUP) }.toTypedArray()
        assertNull(SetupBundle.pick(zip(*nine)), "more unpacked in all than allowed")
        assertNull(SetupBundle.pick(ByteArray(OwnProfile.MAX_ZIP + 1)), "a download over the cap")
    }

    @Test
    fun `a damaged zip is refused`() {
        val whole = zip(file(0, setup(1)))
        val cut = whole.copyOf(whole.size / 2)
        assertNull(SetupBundle.pick(cut))
    }
}
