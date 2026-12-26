package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

/** Owned by Home, outside the carousel so removing its last item still permits undo. */
internal class HomeRemoval(private val store: ContinueStore) {
    var pending by mutableStateOf(emptyList<ContinueEntry>())
        private set

    fun remove(id: Long) {
        val removed = store.remove(id) ?: return
        pending = pending.filterNot { it.anime.id == id } + removed
    }

    fun undo() {
        // Merge by timestamp, preserving progress recorded in the meantime.
        store.restore(pending)
        clear()
    }

    fun clear() {
        pending = emptyList()
    }
}

@Composable
internal fun HomeRemovalNotice(removal: HomeRemoval, modifier: Modifier = Modifier) {
    val pending = removal.pending
    if (pending.isEmpty()) return
    LaunchedEffect(removal, pending) {
        delay(6_000)
        removal.clear()
    }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.background(AniLifeColors.Card, shape).border(1.dp, AniLifeColors.Border, shape)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val count = if (pending.size == 1) "" else " ×${pending.size}"
        Text(uiText(UiText.CONTINUE_REMOVED) + count, Modifier.weight(1f, fill = false),
            color = AniLifeColors.CardForeground, fontSize = 13.sp)
        GlassButton(onClick = removal::undo, compact = true, accent = true) {
            Text(uiText(UiText.THEME_UNDO))
        }
    }
}
