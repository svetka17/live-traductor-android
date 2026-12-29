package io.github.svetka17.livetraductor

import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.mutableStateOf
import android.content.ClipboardManager
import androidx.compose.ui.text.TextRange
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import java.io.File
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-rRU-w360dp-h800dp")
class HomeTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    private fun capture(name: String) {
        val surface = app.runOnIdle {
            val view = app.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        val out = File("build/reports/screens/$name.png")
        out.parentFile?.mkdirs()
        out.outputStream().use { surface.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w800dp-h360dp-land-night")
    fun landscapeDark() {
        app.onNodeWithContentDescription("Модели и диагностика").assertIsDisplayed()
        app.onNodeWithText("Начать").assertIsNotEnabled()
        capture("landscape")
        app.onNodeWithContentDescription("Модели и диагностика").performClick()
        app.onNodeWithText("Проверка перевода").performScrollTo().assertIsDisplayed()
    }

    @Test fun noModelsNavigationAndSwap() {
        app.onNodeWithText("Начать").assertIsNotEnabled()
        app.onNodeWithText("Добавьте модели").assertIsDisplayed()
        capture("home")
        app.onNodeWithContentDescription("Поменять языки местами").performClick()
        app.onNodeWithText("Русский").performClick()
        app.onNodeWithText("Английский").performClick()
        app.onNodeWithText("English").assertIsDisplayed()
        app.onNodeWithText("Выбрать модели").performClick()
        app.onNodeWithText("Выбрать папку").assertIsEnabled()
        app.onNodeWithText("Выбрать файлы").assertIsEnabled()
        capture("models")
        for (pack in Pack.entries) app.onNodeWithText(pack.filename).performScrollTo().assertIsDisplayed()
        app.onNodeWithContentDescription("Назад").performClick()
        app.onNodeWithText("Выбрать модели").assertIsDisplayed()
    }

    @Test fun draftReplacedOnSameCard() {
        val phrase = Phrase(Key(1, 0), 1, Direction(), "¿Os viene bien mañana sobre las doce y cuarto?", false)
        val card = CardData(phrase, 0, "Вам удобно завтра")
        val state = mutableStateOf(Screen(packs = Pack.entries.toSet(), active = true,
            listening = true, cards = listOf(card)))
        app.runOnUiThread {
            val vm = ViewModelProvider(app.activity)[Conversation::class.java]
            app.activity.setContent { LiveTheme { Home(state.value, vm, {}, {}) } }
        }
        app.onNodeWithText("Черновик").assertIsDisplayed()
        val translated = "Вам удобно завтра примерно в четверть первого?"
        app.runOnUiThread {
            state.value = state.value.copy(cards = listOf(card.copy(
                phrase = phrase.copy(final = true), translation = translated, done = true)))
        }
        app.onNodeWithText("Черновик").assertDoesNotExist()
        app.onNodeWithText(translated).assertIsDisplayed()
        app.onAllNodesWithText(phrase.text).assertCountEquals(1)
        capture("fixture")
        app.onNodeWithText("Очистить").performClick()
        app.onNodeWithText("Очистить разговор?").assertIsDisplayed()
        app.onNodeWithText("Отмена").performClick()
        app.onNodeWithText(translated).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun copyAndEditInMiddleOfPhrase() {
        val phrase = Phrase(Key(1, 0), 1, Direction(), "Hola Ana", true)
        val card = CardData(phrase, 1, "Привет, Ана", done = true)
        var submitted: Pair<Phrase, String>? = null
        app.runOnUiThread {
            app.activity.setContent { LiveTheme {
                Feed(listOf(card), true) { original, text -> submitted = original to text }
            } }
        }
        for ((label, expected) in listOf("Скопировать оригинал" to phrase.text, "Скопировать перевод" to card.translation)) {
            app.onNodeWithContentDescription(label).performClick()
            app.runOnIdle {
                val clip = app.activity.getSystemService(ClipboardManager::class.java).primaryClip!!
                org.junit.Assert.assertEquals(expected, clip.getItemAt(0).text.toString())
                org.junit.Assert.assertTrue(clip.description.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
            }
        }
        app.onNodeWithContentDescription("Исправить фразу").performClick()
        app.onNode(hasSetTextAction()).performTextClearance()
        app.onNodeWithText("Перевести заново").assertIsNotEnabled()
        app.onNodeWithText("Отмена").performClick()
        app.runOnIdle { org.junit.Assert.assertNull(submitted) }
        app.onNodeWithContentDescription("Исправить фразу").performClick()
        app.onNode(hasSetTextAction()).performTextInputSelection(TextRange(4))
        app.onNode(hasSetTextAction()).performTextInput(",")
        app.onNodeWithText(card.translation).assertIsDisplayed()
        capture("correction")
        app.onNodeWithText("Перевести заново").performClick()
        app.runOnIdle { org.junit.Assert.assertEquals(phrase to "Hola, Ana", submitted) }
    }

    @Test fun liveConversationAndFontControls() {
        val lines = listOf(
            "La cita es el 12 de marzo a las 10:30." to "Приём 12 марта в 10:30.",
            "Son 24,50 € en total." to "Итого 24,50 €.",
            "Lo que sí tiene que traer es…" to "Что вам обязательно нужно принести, так это…"
        )
        val cards = lines.mapIndexed { i, (src, dst) ->
            CardData(Phrase(Key(1,i), 1, Direction(), src, i != 2), 67325000L + i*7000, dst, done = i != 2)
        }
        val screen = Screen(packs = Pack.entries.toSet(), active = true, listening = true, cards = cards)
        app.runOnUiThread {
            val vm = ViewModelProvider(app.activity)[Conversation::class.java]
            app.activity.setContent { LiveTheme { Home(screen, vm, {}, {}) } }
        }
        app.onNodeWithText("Escuchando…").assertIsDisplayed()
        app.onNodeWithText("Сохранить").assertIsEnabled()
        app.onNodeWithText("A+").performClick()
        app.onNodeWithText("A−").performClick()
        app.onNodeWithText(lines.last().second).assertIsDisplayed()
        capture("live")
    }

    @Test fun automaticRussianWithSpanishSelected() {
        val s = Screen(pair = Direction(Lang.ES, Lang.RU), packs = Pack.entries.toSet(),
            active = true, listening = true, automatic = true, detected = Direction(Lang.RU, Lang.ES))
        app.runOnUiThread {
            val vm = ViewModelProvider(app.activity)[Conversation::class.java]
            app.activity.setContent { LiveTheme { Home(s, vm, {}, {}) } }
        }
        app.onNodeWithText("Авто · RU → ES").assertIsDisplayed()
        app.onNodeWithContentDescription("Автоопределение языка").assertIsOn()
        capture("autorussian")
    }
}
