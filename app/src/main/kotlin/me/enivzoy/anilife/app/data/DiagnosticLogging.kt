package me.enivzoy.anilife.app.data

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.filter.Filter
import ch.qos.logback.core.spi.FilterReply
import io.github.oshai.kotlinlogging.KotlinLogging

private val diagnosticLogger = KotlinLogging.logger("AniLife.diagnostics")

object DiagnosticLogging {
    @Volatile var linuxPreview: Boolean = false
        private set

    /** Set once at desktop startup. Never persist the release policy in user preferences. */
    fun configureBuild(version: String) {
        linuxPreview = linuxHost() && version.substringAfter('-', "").uppercase() in
            setOf("PRE", "PRERELEASE", "TESTING")
    }

	@Volatile var enabled: Boolean = false
	@Volatile internal var suppressedForSession: Boolean = false
	val active: Boolean get() = enabled && !suppressedForSession

	/** Applies the saved preference plus the experimental-feature safety policy. */
	fun syncWith(settings: AppSettings) {
		enabled = settings.effectiveDiagnosticsEnabled
		if (!enabled) RuntimeDiagnostics.clear()
	}

	/** Local-only session context: no account data, tokens, headers or paths. */
	fun logSessionContext(settings: AppSettings, appVersion: String) {
		if (!active) return
		diagnosticLogger.info {
			"diagnostics session app=$appVersion os=${System.getProperty("os.name")} " +
				"java=${System.getProperty("java.version")} " +
				"experiments=${settings.experimentalFeatureNames.joinToString(",").ifEmpty { "none" }}"
		}
	}

	fun suppressForSession() {
		suppressedForSession = true
		RuntimeDiagnostics.clear()
		me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs.suppressForSession()
		me.enivzoy.anilife.core.diagnostics.MemoryProfiler.stop()
	}
}

class DiagnosticFileFilter : Filter<ILoggingEvent>() {
	override fun decide(event: ILoggingEvent): FilterReply {
		// Errors must reach disk even when the user has diagnostics off: they are the only
		// evidence for a failed startup or an uncaught exception in a GUI build without a console.
		if (event.level.isGreaterOrEqual(Level.ERROR)) return FilterReply.NEUTRAL
		return if (DiagnosticLogging.active) FilterReply.NEUTRAL else FilterReply.DENY
	}
}
