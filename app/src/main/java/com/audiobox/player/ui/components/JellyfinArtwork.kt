package com.audiobox.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import android.content.Context
import com.audiobox.player.data.jellyfin.JellyfinApiClient
import com.audiobox.player.data.jellyfin.JellyfinAuthManager

/** Creates Coil requests with Jellyfin's supported auth header, keeping tokens out of image URLs. */
@Composable
fun jellyfinArtworkRequest(url: String, decodeSizePx: Int? = null): ImageRequest {
    val context = LocalContext.current
    val authManager = remember(context) { JellyfinAuthManager(context) }
    val session = authManager.getSession()
    return remember(url, decodeSizePx, session?.accessToken, session?.serverUrl) {
        createArtworkRequest(context, url, authManager, decodeSizePx = decodeSizePx)
    }
}

/** Shared request factory so theme extraction uses the same Coil cache and Jellyfin auth as artwork UI. */
fun createArtworkRequest(
    context: Context,
    url: String,
    authManager: JellyfinAuthManager = JellyfinAuthManager(context),
    softwareBitmap: Boolean = false,
    decodeSizePx: Int? = null
): ImageRequest {
    val session = authManager.getSession()
    return ImageRequest.Builder(context)
        .data(url)
        .apply { if (softwareBitmap) allowHardware(false) }
        .apply { decodeSizePx?.let { size(it, it) } }
        .apply {
            if (session != null && url.startsWith("${session.serverUrl.trimEnd('/')}/")) {
                val client = JellyfinApiClient(authManager.deviceId)
                client.authorizationHeaders(session.accessToken).forEach { (name, value) -> addHeader(name, value) }
            }
        }
        .build()
}
