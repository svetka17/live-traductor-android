package io.github.svetka17.livetraductor

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

@Composable internal fun CopyButton(text: String, description: Int) {
    if (text.isBlank()) return
    val context = LocalContext.current
    val label = stringResource(description)
    IconButton(onClick = {
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }) { Icon(painterResource(R.drawable.ic_copy), label) }
}

@Composable internal fun CorrectionEditor(card: CardData, close: () -> Unit, active: Boolean, pause: () -> Unit, submit: (Phrase, String) -> Unit) {
    val initial = (card.correction ?: card.phrase).text
    var field by remember(card.phrase) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val pair = card.phrase.pair
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.widthIn(max = 760.dp).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (active) TextButton(pause) { Text(stringResource(R.string.pause_edit)) }
            Text(stringResource(R.string.edit_phrase), style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(field, { field = it }, Modifier.fillMaxWidth(),
                label = { Text("${pair.from.name} → ${pair.to.name}") }, minLines = 2, maxLines = 6)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { submit(card.phrase, field.text); close() }, enabled = field.text.isNotBlank()) {
                    Text(stringResource(R.string.retranslate))
                }
            }
        }
    }
}
