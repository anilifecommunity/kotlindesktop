package me.enivzoy.anilife.app

import androidx.compose.ui.awt.ComposeWindow
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowStateListener
import javax.swing.Timer
import me.enivzoy.anilife.app.data.DiagnosticLogging

private val log = KotlinLogging.logger("AniLife.linux.window")

/** Let the WM settle before reconciling decoration changes and the Swing/Skia client area. */
internal class LinuxWindowLayout(private val frame: ComposeWindow) : ComponentAdapter(), AutoCloseable {
    private val settled = Timer(160) { refresh() }.apply { isRepeats = false }
    private val stateListener = WindowStateListener { settled.restart() }

    init {
        frame.addComponentListener(this)
        frame.addWindowStateListener(stateListener)
        settled.start()
    }

    override fun componentShown(e: ComponentEvent) = settled.restart()
    override fun componentResized(e: ComponentEvent) = settled.restart()
    override fun componentHidden(e: ComponentEvent) = settled.stop()

    private fun refresh() {
        if (!frame.isShowing || frame.isMinimized) return
        val root = frame.rootPane
        val before = root.size
        // AWT may still have the old frame insets when Compose receives the resize.
        // Never resize the outer frame here: the compositor owns tiles and work areas.
        frame.invalidate()
        root.invalidate()
        frame.contentPane.invalidate()
        frame.validate()
        frame.repaint()
        if (DiagnosticLogging.active) {
            val area = frame.graphicsConfiguration.bounds
            val insets = frame.insets
            log.info {
                "placement=${frame.placement} renderer=${frame.renderApi} " +
                    "display=${area.width}x${area.height} frame=${frame.width}x${frame.height} " +
                    "insets=$insets rootBefore=${before.width}x${before.height} " +
                    "root=${root.width}x${root.height} content=${frame.contentPane.width}x${frame.contentPane.height}"
            }
        }
    }

    override fun close() {
        settled.stop()
        frame.removeComponentListener(this)
        frame.removeWindowStateListener(stateListener)
    }
}
