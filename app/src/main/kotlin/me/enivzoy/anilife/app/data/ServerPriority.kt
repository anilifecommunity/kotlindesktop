package me.enivzoy.anilife.app.data

data class ServerPreference(
	val provider: String = "",
	val server: String = "",
	val enabled: Boolean = true,
	val audioKinds: Set<String> = emptySet(),
	val languages: Set<String> = emptySet(),
) {
	fun matches(source: AnimeVideoSource): Boolean =
		provider.isNotBlank() && server.isNotBlank() &&
			provider.trim().equals(source.provider.trim(), ignoreCase = true) &&
			server.trim().equals(source.server.trim(), ignoreCase = true)
}

internal fun mergeDiscoveredServers(existing: List<ServerPreference>, sources: List<AnimeVideoSource>): List<ServerPreference> {
	val result = existing.filter { it.provider.isNotBlank() && it.server.isNotBlank() }.toMutableList()
	sources.forEach { source ->
		if (source.provider.isBlank() || source.server.isBlank()) return@forEach
		val index = result.indexOfFirst { it.matches(source) }
		val kinds = when {
			source.audioKind.equals("multi", true) -> setOf("sub", "dub")
			source.audioKind.equals("original", true) || source.audio.equals("Sub", true) -> setOf("sub")
			else -> setOf("dub")
		}
		val languages = source.audioLanguage.code?.let { setOf(source.resolvedLanguage) } ?: emptySet()
		if (index < 0) {
			result.add(ServerPreference(source.provider.trim(), source.server.trim(), audioKinds = kinds, languages = languages))
		} else {
			val current = result[index]
			val merged = current.copy(
				audioKinds = current.audioKinds + kinds,
				languages = current.languages + languages,
			)
			if (merged != current) result[index] = merged
		}
	}
	return result
}

internal fun prioritizeServers(sources: List<AnimeVideoSource>, preferences: List<ServerPreference>): List<AnimeVideoSource> =
	sources.filter { source -> preferences.none { !it.enabled && it.matches(source) } }
		.sortedBy { source -> preferences.indexOfFirst { it.enabled && it.matches(source) }.let { if (it < 0) preferences.size else it } }
