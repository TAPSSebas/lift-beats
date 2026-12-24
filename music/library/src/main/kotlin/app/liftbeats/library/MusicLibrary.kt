package app.liftbeats.library

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.IOException

data class LibraryState(
    val library: Library = Library.EMPTY,
    val loading: Boolean = true,
    /** Whether Android lets the app see the music on this phone. Imported folders work without it. */
    val allowed: Boolean = false,
    val folders: List<String> = emptyList(),
    val problem: String? = null,
)

/** Finds the music on this phone and keeps the playlists. Nothing here leaves the phone. */
class MusicLibrary private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resolver = context.contentResolver
    private val importsFile = AtomicFile(File(context.filesDir, "imported.json"))
    private val playlistsFile = AtomicFile(File(context.filesDir, "playlists.json"))
    private val art = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    private val _playlists = MutableStateFlow(Playlists())
    val playlists = _playlists.asStateFlow()
    private var scan: Job? = null

    init {
        readPlaylists()
        // Songs copied to the phone while the app is open appear by themselves.
        resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh(waitMs = 1_500)
        })
        refresh()
    }

    fun allowed() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun refresh(waitMs: Long = 0) {
        scan?.cancel()
        scan = scope.launch {
            delay(waitMs) // Android reports each copied file separately, so wait for a quiet moment.
            val allowed = allowed()
            val songs = withContext(Dispatchers.IO) { merge(if (allowed) scanPhone() else emptyList(), readImports()) }
            _state.update { it.copy(library = Library(songs), loading = false, allowed = allowed, folders = folders().map(::folderName)) }
        }
    }

    // --- Imported folders ---

    /** Adds every song in a folder that the user picked, including its subfolders. */
    fun importFolder(tree: Uri) {
        try {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            _state.update { it.copy(problem = "Android did not give lasting access to that folder. Choose another one.") }
            return
        }
        rescanFolders()
    }

    /** Reads the picked folders again. Slow for big folders, so the result is saved. */
    fun rescanFolders() {
        scan?.cancel()
        scan = scope.launch {
            _state.update { it.copy(loading = true) }
            val known = withContext(Dispatchers.IO) { readImports().associateBy { it.id } }
            val found = withContext(Dispatchers.IO) {
                folders().flatMap { walk(it, DocumentsContract.getTreeDocumentId(it), folderName(it), known, 0) }
                    .also { list -> write(importsFile, JSONArray(list.map { it.toJson() }).toString()) }
            }
            if (found.isEmpty()) _state.update { it.copy(problem = "No supported music was found in the folders you added.") }
            refresh()
        }
    }

    fun removeFolders() {
        folders().forEach { resolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        importsFile.delete()
        refresh()
    }

    fun clearProblem() = _state.update { it.copy(problem = null) }

    private fun folders() = resolver.persistedUriPermissions.map { it.uri }.filter { DocumentsContract.isTreeUri(it) }
    private fun folderName(tree: Uri) = DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').substringAfterLast('/').ifEmpty { "Storage" }

    private fun walk(tree: Uri, id: String, name: String, known: Map<String, Song>, depth: Int): List<Song> {
        if (depth > 12) return emptyList()
        val found = mutableListOf<Song>()
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        runCatching {
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val child = c.getString(0)
                    val file = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        found += walk(tree, child, file, known, depth + 1)
                    } else if (isMusic(file)) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                        found += known[uri.toString()] ?: readTags(uri, file, name, c.getLong(3) / 1000) ?: continue
                    }
                }
            }
        } // A folder that vanished, such as on a removed memory card, simply has no songs.
        return found
    }

    /** Null when the file is damaged or not really music. */
    private fun readTags(uri: Uri, file: String, folder: String, added: Long): Song? {
        val tags = MediaMetadataRetriever()
        return try {
            tags.setDataSource(context, uri)
            fun tag(key: Int) = tags.extractMetadata(key)?.trim()?.ifEmpty { null }
            Song(
                uri.toString(), tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: file.substringBeforeLast('.'),
                tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: Song.UNKNOWN_ARTIST,
                tag(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: Song.UNKNOWN_ALBUM, folder,
                tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null,
                tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.substringBefore('/')?.toIntOrNull() ?: 0, added,
            )
        } catch (_: RuntimeException) {
            null
        } finally {
            tags.release()
        }
    }

    private fun readImports(): List<Song> = read(importsFile)?.let { text ->
        try { JSONArray(text).let { a -> List(a.length()) { Song.fromJson(a.getJSONObject(it)) } } } catch (_: JSONException) { null }
    }.orEmpty()

    // --- Android's own music index ---

    @SuppressLint("InlinedApi")
    private fun scanPhone(): List<Song> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val found = mutableListOf<Song>()
        runCatching {
            resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val file = c.getString(8) ?: continue
                    if (!isMusic(file) || c.getLong(5) <= 0) continue
                    fun text(i: Int, unknown: String) = c.getString(i)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: unknown
                    found += Song(
                        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)).toString(),
                        text(1, file.substringBeforeLast('.')), text(2, Song.UNKNOWN_ARTIST), text(3, Song.UNKNOWN_ALBUM),
                        c.getString(4)?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null } ?: "Storage",
                        c.getLong(5), c.getInt(6), c.getLong(7),
                    )
                }
            }
        }
        return found
    }

    // --- Cover art ---

    /** The cover stored with the song, or null when it has none. */
    suspend fun artwork(id: String, pixels: Int): Bitmap? {
        val key = "$id@$pixels"
        art.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val uri = Uri.parse(id)
            runCatching {
                if (uri.authority == MediaStore.AUTHORITY) resolver.loadThumbnail(uri, Size(pixels, pixels), null)
                else MediaMetadataRetriever().let { tags ->
                    try { tags.setDataSource(context, uri); tags.embeddedPicture?.let { decode(it, pixels) } } finally { tags.release() }
                }
            }.getOrNull()?.also { art.put(key, it) }
        }
    }

    private fun decode(bytes: ByteArray, pixels: Int): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var sample = 1
        while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= pixels) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // --- Playlists ---

    fun changePlaylists(change: (Playlists) -> Playlists) {
        val next = change(_playlists.value)
        if (next == _playlists.value) return
        _playlists.value = next
        write(playlistsFile, next.toJson())
    }

    private fun readPlaylists() {
        val text = read(playlistsFile) ?: return
        val saved = Playlists.fromJson(text)
        if (saved != null) _playlists.value = saved
        else playlistsFile.baseFile.copyTo(File(context.filesDir, "playlists-damaged.json"), overwrite = true)
    }

    private fun read(f: AtomicFile) = try { f.readFully().decodeToString() } catch (_: IOException) { null }

    /** Written in full before it replaces the old file, so a crash cannot leave half a file. */
    private fun write(f: AtomicFile, text: String) {
        try {
            val out = f.startWrite()
            try { out.write(text.toByteArray()); f.finishWrite(out) } catch (e: IOException) { f.failWrite(out); throw e }
        } catch (_: IOException) {
            _state.update { it.copy(problem = "Could not save. The phone's storage may be full.") }
        }
    }

    companion object {
        val PERMISSION = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        private val FORMATS = setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "oga", "opus")
        internal fun isMusic(file: String) = file.substringAfterLast('.', "").lowercase() in FORMATS

        /** The same file can be found by Android and in a picked folder; it is then listed once. */
        internal fun merge(phone: List<Song>, imported: List<Song>): List<Song> {
            fun key(s: Song) = Triple(s.title.lowercase(), s.artist.lowercase(), s.durationMs / 1000)
            val seen = phone.mapTo(HashSet(), ::key)
            return phone + imported.filter { key(it) !in seen }
        }

        @SuppressLint("StaticFieldLeak") // Holds the application context only.
        private var instance: MusicLibrary? = null
        fun get(context: Context) = instance ?: MusicLibrary(context.applicationContext).also { instance = it }
    }
}
