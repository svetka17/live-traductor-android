package io.github.svetka17.livetraductor

import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ModelImportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun matchingNamesAndBrowserDuplicates() {
        for (pack in Pack.entries) {
            assertEquals(pack, packForName(pack.filename.uppercase()))
            assertEquals(pack, packForName(pack.filename.substringBeforeLast(".") + " (1)." + pack.filename.substringAfterLast(".")))
        }
        assertEquals(Pack.RU, packForName("en-ru-uk.tzf (2).gz"))
        assertNull(packForName("en-ru-uk.tzf.gz.exe"))
        assertNull(packForName("tinylid.bin"))
        assertNull(packForName("notes.txt"))
    }

    @Test fun preparedFolderHasFiveKnownFilesOnly() {
        for (pack in Pack.entries) folder.newFile(pack.filename).writeText(pack.name)
        folder.newFile("unrelated.txt")
        val seen = mutableSetOf<Pack>()
        val report = importMissing(stagedModels(folder.root), emptySet(), {}) { pack, stream ->
            assertEquals(pack.name, stream.readBytes().decodeToString())
            assertTrue(seen.add(pack))
        }
        assertEquals(Pack.entries.toSet(), seen)
        assertEquals(ImportReport(5, 0, emptyList()), report)
    }

    @Test fun badFileDoesNotPreventGoodFilesOrReplaceInstalledOnes() {
        fun candidate(pack: Pack, ok: Boolean) = ModelInput(pack) { ByteArrayInputStream(byteArrayOf(if (ok) 1 else 0)) }
        val inputs = listOf(ModelInput(Pack.MT) { error("already installed") },
            candidate(Pack.VAD, false), candidate(Pack.RU, false), candidate(Pack.RU, true),
            candidate(Pack.ES, true))
        val report = importMissing(inputs, setOf(Pack.MT), {}) { _, input ->
            if (input.read() != 1) throw InvalidPack()
        }
        assertEquals(ImportReport(2, 1, listOf(Pack.VAD)), report)
    }

    @Test fun cancellingStopsBatchBeforeNextFile() {
        var opened = 0
        val inputs = Pack.entries.map { ModelInput(it) { opened++; ByteArrayInputStream(byteArrayOf()) } }
        assertThrows(CancellationException::class.java) {
            importMissing(inputs, emptySet(), {}) { _, _ -> throw CancellationException() }
        }
        assertEquals(1, opened)
    }

    @Test fun automaticOnlyWhenBothSidesAvailable() {
        val full = Screen(packs = Pack.entries.toSet())
        assertTrue(full.applyMode(true).automatic)
        assertFalse(full.applyMode(false).automatic)
        for (pack in Pack.entries) {
            val partial = full.copy(packs = full.packs - pack).applyMode(true)
            assertFalse(partial.automatic)
            if (pack in setOf(Pack.RU, Pack.LID)) assertTrue(partial.ready)
        }
    }
}
