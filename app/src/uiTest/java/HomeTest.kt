package io.github.svetka17.livetraductor

import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.mutableStateOf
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
        app.onNodeWithText("Английский").assertIsDisplayed()
        app.onNodeWithText("Выбрать модели").performClick()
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
}
