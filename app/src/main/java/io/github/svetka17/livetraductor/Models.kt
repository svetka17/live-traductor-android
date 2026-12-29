package io.github.svetka17.livetraductor

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

enum class Lang(val code: String) { ES("es"), RU("ru"), EN("en") }
data class Direction(val from: Lang = Lang.ES, val to: Lang = Lang.RU) {
    init { require(from != to) }
    fun swap() = Direction(to, from)
}

enum class Pack(val filename: String, val size: Long, val sha: String) {
    LID("tinylid.bin.gz", 4443098, "fd4535843d26625a3267b5ca269e145007c62188da718672930bb409653e64bc"),
    VAD("silero_vad.onnx.gz", 2204103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
    ES("en-es-it-pt.tzf.gz", 36923569, "93d31b5893148bc52012611ad0075fd84d1b51eee5b32bac8fca39fa1c8afdf3"),
    RU("en-ru-uk.tzf.gz", 38257705, "78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69"),
    MT("VoxNexus-MT-0.6B-Q4_0.gguf", 362850848, "8e5bb02399d158d5d4ddf0f9a705115b60d8c2af4f301de43d2bcea7e2b9cd97")
}

fun Set<Pack>.recognizer(lang: Lang, loaded: Pack? = null): Pack? = when (lang) {
    Lang.ES -> Pack.ES
    Lang.RU -> Pack.RU
    Lang.EN -> listOfNotNull(loaded, Pack.ES, Pack.RU).firstOrNull { it in this }
}?.takeIf { it in this }

fun Set<Pack>.ready(lang: Lang) = Pack.VAD in this && Pack.MT in this && recognizer(lang) != null

class NoSpace : IOException()
class InvalidPack : IOException()

interface ModelStore {
    fun file(pack: Pack): File
    fun available(): Set<Pack>
    fun remove(pack: Pack)
    fun install(pack: Pack, input: InputStream, checkActive: () -> Unit, validate: (File) -> Unit)
}

class PrivateModels(private val root: File) : ModelStore {
    override fun file(pack: Pack) = File(root, pack.filename.removeSuffix(".gz"))
    override fun available() = Pack.entries.filter { file(it).length() == it.size }.toSet()
    override fun remove(pack: Pack) { Files.deleteIfExists(file(pack).toPath()) }

    @android.annotation.SuppressLint("UsableSpace") // Do not evict other apps’ caches for a manual import.
    override fun install(pack: Pack, input: InputStream, checkActive: () -> Unit, validate: (File) -> Unit) {
        root.mkdirs()
        atomicImport(file(pack), input, pack.size, pack.sha, root.usableSpace, checkActive, validate, pack != Pack.MT)
    }
}

// One writer. A failed copy, checksum, native probe or cancellation leaves the old inode intact.
internal fun atomicImport(
    target: File, source: InputStream, size: Long, sha: String, free: Long,
    checkActive: () -> Unit, validate: (File) -> Unit, compressed: Boolean = true
) {
    if (free < size + 8L * 1024 * 1024) throw NoSpace()
    val tmp = File(target.parentFile, target.name + ".part")
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = ByteArray(128 * 1024)
        var copied = 0L
        val stream = if (compressed) GZIPInputStream(source.buffered()) else source
        stream.use {
            FileOutputStream(tmp).use { output ->
                while (true) {
                    checkActive()
                    val n = it.read(bytes)
                    if (n < 0) break
                    copied += n
                    if (copied > size) throw InvalidPack()
                    output.write(bytes, 0, n)
                    digest.update(bytes, 0, n)
                }
                if (copied != size) throw InvalidPack()
                output.fd.sync()
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != sha) throw InvalidPack()
        if (!compressed && tmp.inputStream().use { it.readNBytesCompat(4) } != "GGUF") throw InvalidPack()
        checkActive()
        validate(tmp)
        checkActive()
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally { tmp.delete() }
}

private fun InputStream.readNBytesCompat(size: Int): String {
    val bytes = ByteArray(size)
    DataInputStream(this).readFully(bytes)
    return bytes.decodeToString()
}
