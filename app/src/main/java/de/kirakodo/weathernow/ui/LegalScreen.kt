package de.kirakodo.weathernow.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.Legal

/** Rechtstext direkt in der App (Sven 28.12.2026: keine Weiterleitung). Links zwischen den Texten bleiben hier. */
@Composable
fun LegalScreen(slug: String, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val wn = LocalWn.current
    val ctx = LocalContext.current
    val blocks = remember(slug) {
        Legal.parse(ctx.assets.open(Legal.asset(slug)).bufferedReader().use { it.readText() })
    }
    val link = TextLinkStyles(SpanStyle(color = wn.accent, fontWeight = FontWeight.Bold))
    fun inline(text: String): AnnotatedString = buildAnnotatedString {
        Legal.inline(text).forEach { p ->
            when {
                p.href == null -> if (p.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p.text) } else append(p.text)
                p.href.startsWith(Legal.INTERNAL) ->
                    withLink(LinkAnnotation.Clickable(p.href, link) { onOpen(p.href.removePrefix(Legal.INTERNAL)) }) { append(p.text) }
                else -> withLink(LinkAnnotation.Url(p.href, link)) { append(p.text) }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", tint = wn.ink) }
            Text(Legal.title(slug), color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        // Neue Seite beginnt wieder oben
        key(slug) {
            SelectionContainer(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                    blocks.forEach { b ->
                        when (b.kind) {
                            Legal.Kind.HEADING -> Text(b.text, color = wn.accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
                            Legal.Kind.ITEM -> Row(Modifier.padding(top = 6.dp)) {
                                Text("•", color = wn.muted, fontSize = 15.sp, modifier = Modifier.padding(end = 8.dp))
                                Text(inline(b.text), color = wn.ink, fontSize = 15.sp, lineHeight = 22.sp)
                            }
                            Legal.Kind.TEXT -> Text(inline(b.text), color = wn.ink, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }
}
