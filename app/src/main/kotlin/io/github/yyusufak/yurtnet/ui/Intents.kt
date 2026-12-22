package io.github.yyusufak.yurtnet.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.net.toUri
import io.github.yyusufak.yurtnet.R

internal fun openUrl(context: Context, url: String) =
    startSafely(context, listOf(Intent(Intent.ACTION_VIEW, url.toUri())), R.string.msg_no_browser)

/** Opens the system share sheet with [text]. */
internal fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startSafely(context, listOf(Intent.createChooser(send, null)), R.string.msg_no_share_app)
}

/** Starts the first intent something can handle; [failure] is shown when none can. */
internal fun startSafely(context: Context, intents: List<Intent>, @StringRes failure: Int) {
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next one.
        }
    }
    Toast.makeText(context, failure, Toast.LENGTH_SHORT).show()
}

internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DNS", text))
}
