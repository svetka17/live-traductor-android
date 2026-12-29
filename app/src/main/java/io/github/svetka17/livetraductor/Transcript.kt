package io.github.svetka17.livetraductor

import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun clockLabel(time: Long, date: Boolean = false): String =
    SimpleDateFormat(if (date) "dd.MM.yyyy  HH:mm:ss" else "HH:mm:ss", Locale.ROOT).format(Date(time))

internal fun transcript(cards: List<CardData>): String = buildString {
    for (card in cards) {
        val p = card.phrase
        if (!p.final || (!card.done && !card.failed)) continue
        appendLine(clockLabel(card.time, true))
        appendLine("${p.pair.from}  ${p.text}")
        appendLine("${p.pair.to}  ${card.translation.ifBlank { "—" }}")
        appendLine()
    }
}

// Only user-initiated snapshots, private to the application, never audio.
internal class Archive(private val dir: File) {
    fun entries() = dir.listFiles()?.filter { it.extension == "txt" }?.sortedByDescending { it.name }.orEmpty()
    fun save(text: String): File {
        require(text.isNotBlank())
        dir.mkdirs()
        val tmp = File.createTempFile("tmp", ".part", dir)
        try {
            tmp.writeText(text)
            val target = File(dir, "${System.currentTimeMillis()}-${UUID.randomUUID()}.txt")
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return target
        } finally { tmp.delete() }
    }
}

private const val month = "(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря|enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|octubre|noviembre|diciembre|january|february|march|april|may|june|july|august|september|october|november|december)"
private const val amount = """(?:\d{1,3}(?:[ .,]\d{3})+|\d+)(?:[.,]\d{1,2})?"""
private val details = Regex(
    """(?<![\p{L}\d])(?:\d{1,2} (?:de )?$month(?: (?:de )?\d{4})?|$month \d{1,2}(?:,? \d{4})?|""" +
    """\d{1,4}[-./]\d{1,2}[-./]\d{2,4}|\d{1,2}:\d{2}(?::\d{2})?(?: ?[ap]m)?|""" +
    """[€$£₽] ?$amount|$amount ?(?:[€$£₽]|eur|usd|rub|euros?|dollars?|евро|руб(?:лей|ля|ль)?\.?|доллар(?:ов|а)?)|""" +
    """\+?\(?(?:\d[ ()-]{0,3}){6,14}\d)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

internal fun highlights(text: String) = details.findAll(text.replace('\u00a0', ' ').replace('\u202f', ' ')).map { it.range }
