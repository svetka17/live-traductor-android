package io.github.svetka17.livetraductor

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

@Composable internal fun CorrectionEditor(phrase: Phrase, field: TextFieldValue, update: (TextFieldValue) -> Unit,
                                         close: () -> Unit, size: Int, submit: () -> Unit) {
    OutlinedTextField(field, update, Modifier.fillMaxWidth().padding(end = 6.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = size.sp, lineHeight = (size+6).sp),
        label = { Text(phrase.pair.from.flag + " " + stringResource(R.string.edit_phrase)) }, maxLines = 5)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(close) { Text(stringResource(R.string.cancel)) }
        Button(onClick = submit, enabled = field.text.isNotBlank(), contentPadding = PaddingValues(10.dp)) {
            Text(stringResource(R.string.retranslate))
        }
    }
}
