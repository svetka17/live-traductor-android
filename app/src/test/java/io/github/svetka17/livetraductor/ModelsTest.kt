package io.github.svetka17.livetraductor

import java.io.*
import java.util.zip.GZIPOutputStream
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ModelsTest {
    @get:Rule val folder = TemporaryFolder()
    private val gzip get() = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write("abc".toByteArray()) }
    }.toByteArray()
    private val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun replacement() {
        val path = folder.newFile()
        path.writeText("old")
        atomicImport(path, gzip.inputStream(), 3, sha, Long.MAX_VALUE, {}, {})
        assertEquals("abc", path.readText())
    }
    @Test fun failuresKeepOldFile() {
        val path = folder.newFile()
        path.writeText("old")
        for (i in 0..6) {
            val result = runCatching {
                val data = if (i == 0) gzip.copyOf(12) else gzip
                atomicImport(path, data.inputStream(), if (i==1) 2 else 3,
                    when(i) { 2 -> "wrong"; 3 -> null; else -> sha },
                    if (i==4) 0 else Long.MAX_VALUE, { check(i!=5) }, { check(i!=6) })
            }
            assertTrue(result.isFailure)
            assertEquals("old", path.readText())
            assertEquals(1, folder.root.list()!!.size)
        }
    }
    @Test fun directionsAndEnglishReuse() {
        val all = Pack.entries.toSet()
        assertEquals(Pack.RU, all.recognizer(Lang.EN, Pack.RU))
        assertTrue((all - Pack.ES).ready(Lang.EN))
        assertFalse((all - Pack.ES).ready(Lang.ES))
        assertEquals(6, Lang.entries.sumOf { a -> Lang.entries.count { b ->
            runCatching { Direction(a,b).swap() }.isSuccess
        } })
    }
}
