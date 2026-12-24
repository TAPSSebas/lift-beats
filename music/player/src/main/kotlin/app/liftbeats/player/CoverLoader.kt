package app.liftbeats.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import app.liftbeats.library.MusicLibrary
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Album covers for the lock screen. The address it gets is that of the song, not of a picture. */
@OptIn(UnstableApi::class)
internal class CoverLoader(private val context: Context) : BitmapLoader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")
    override fun decodeBitmap(data: ByteArray) = load { BitmapFactory.decodeByteArray(data, 0, data.size) }
    override fun loadBitmap(uri: Uri) = load { MusicLibrary.get(context).artwork(uri.toString(), PIXELS) }

    private fun load(block: suspend () -> Bitmap?): ListenableFuture<Bitmap> {
        val result = SettableFuture.create<Bitmap>()
        scope.launch {
            val picture = runCatching { block() }.getOrNull()
            if (picture != null) result.set(picture) else result.setException(IllegalStateException("No cover"))
        }
        return result
    }

    private companion object { const val PIXELS = 512 }
}
