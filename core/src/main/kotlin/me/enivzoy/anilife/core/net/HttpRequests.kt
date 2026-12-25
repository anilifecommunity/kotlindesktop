package me.enivzoy.anilife.core.net

import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CompletionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Release the HTTP exchange when a screen, episode or resolver no longer needs its result. */
internal suspend fun <T> HttpClient.sendCancellable(
    request: HttpRequest,
    handler: HttpResponse.BodyHandler<T>,
): HttpResponse<T> = suspendCancellableCoroutine { continuation ->
    val response = sendAsync(request, handler)
    continuation.invokeOnCancellation { response.cancel(true) }
    response.whenComplete { value, error ->
        when (error) {
            null -> continuation.resume(value)
            is CompletionException -> continuation.resumeWithException(error.cause ?: error)
            else -> continuation.resumeWithException(error)
        }
    }
}
