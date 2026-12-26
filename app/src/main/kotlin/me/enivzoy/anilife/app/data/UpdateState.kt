package me.enivzoy.anilife.app.data

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val bytes: Long = 0, val total: Long? = null, val paused: Boolean = false) : UpdateState {
        val progress: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }
    }
    data object Cancelling : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState

    val busy: Boolean
        get() = this is Downloading || this is Cancelling || this is Installing
}
