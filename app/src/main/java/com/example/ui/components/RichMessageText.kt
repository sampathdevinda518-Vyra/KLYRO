package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.TextPrimary

private val LINK_OR_MENTION_REGEX = Regex(
    """((?:https?://|www\.)[^\s<>"]+)|(@[a-zA-Z0-9_]{3,24})"""
)

fun extractUrlsFromText(text: String): List<String> =
    LINK_OR_MENTION_REGEX.findAll(text)
        .mapNotNull { it.groups[1]?.value }
        .map { if (it.startsWith("http", ignoreCase = true)) it else "https://$it" }
        .distinct()
        .toList()

@Suppress("DEPRECATION")
@Composable
fun RichMessageText(
    text: String,
    isMine: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = TextPrimary,
    onMentionClick: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val linkColor = if (isMine) Color(0xFFFEF08A) else Color(0xFF93C5FD)
    val mentionColor = if (isMine) Color.White else CrimsonSoft

    val annotated = remember(text, isMine, linkColor, mentionColor) {
        buildAnnotatedString {
            append(text)
            for (match in LINK_OR_MENTION_REGEX.findAll(text)) {
                val urlGroup = match.groups[1]
                val mentionGroup = match.groups[2]
                if (urlGroup != null) {
                    val raw = urlGroup.value
                    val normalized = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
                    addStyle(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline
                        ),
                        start = match.range.first,
                        end = match.range.last + 1
                    )
                    addStringAnnotation("URL", normalized, match.range.first, match.range.last + 1)
                } else if (mentionGroup != null) {
                    val username = mentionGroup.value.removePrefix("@").lowercase()
                    addStyle(
                        style = SpanStyle(
                            color = mentionColor,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (isMine) TextDecoration.Underline else TextDecoration.None
                        ),
                        start = match.range.first,
                        end = match.range.last + 1
                    )
                    addStringAnnotation("MENTION", username, match.range.first, match.range.last + 1)
                }
            }
        }
    }

    ClickableText(
        text = annotated,
        style = style.copy(color = color),
        modifier = modifier,
        onClick = { offset ->
            val urlHit = annotated.getStringAnnotations("URL", offset, offset).firstOrNull()
            if (urlHit != null) {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlHit.item)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Link", urlHit.item))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }
                return@ClickableText
            }
            val mentionHit = annotated.getStringAnnotations("MENTION", offset, offset).firstOrNull()
            if (mentionHit != null) {
                onMentionClick?.invoke(mentionHit.item)
            }
        }
    )
}
