package me.enivzoy.anilife.app.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.ProviderHealth
import me.enivzoy.anilife.app.data.SeriesProviderPerformanceStoreInstance
import me.enivzoy.anilife.app.data.isNsfwProviderName
import me.enivzoy.anilife.app.data.providerHealth
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

@Composable
internal fun ProviderHealthCard(provider: String) {
    if (isNsfwProviderName(provider)) return
    val history = key(provider) {
        produceState<ProviderHealth?>(null) {
            value = withContext(Dispatchers.IO) {
                providerHealth(provider, SeriesProviderPerformanceStoreInstance.snapshot())
            }
        }.value
    } ?: return
    InspectorSectionTitle(uiText(UiText.HEALTH_TITLE))
    InspectorCard {
        if (history.requests + history.playbackAttempts == 0L) {
            Text(uiText(UiText.HEALTH_NO_DATA), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        }
        if (history.requests > 0) {
            InspectorDetail(uiText(UiText.HEALTH_REQUESTS), "${history.successfulRequests} / ${history.requests}")
        }
        if (history.timeouts > 0) InspectorDetail(uiText(UiText.HEALTH_TIMEOUTS), history.timeouts.toString())
        if (history.playbackAttempts > 0) {
            InspectorDetail(uiText(UiText.HEALTH_PLAYBACK), "${history.started} / ${history.playbackAttempts}")
        }
        history.lookupMs?.let { InspectorDetail(uiText(UiText.HEALTH_LATENCY), "$it ms") }
        history.downloadBps?.let { InspectorDetail(uiText(UiText.HEALTH_DOWNLOAD), transferRateLabel(it)) }
        if (history.coolingDown) {
            Text(uiText(UiText.HEALTH_COOLDOWN), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
        }
    }
}
