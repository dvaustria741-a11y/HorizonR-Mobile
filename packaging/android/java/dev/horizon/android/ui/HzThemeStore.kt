package dev.horizon.android.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.horizon.android.ui.theme.HzActiveTheme
import dev.horizon.android.ui.theme.HzThemeAssets
import dev.horizon.android.ui.theme.HzThemeColors
import dev.horizon.android.ui.theme.HzThemeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** One theme the server offers. The pack itself is only downloaded when the user asks for it. */
internal data class HzCatalogEntry(
    val id: String,
    val name: String,
    val tagline: String,
    val colors: HzThemeColors,
    val pack: String,
    val thumb: String,
    val size: Long,
    val sha256: String
)

/**
 * Theme packs are not in the APK. The app reads a small catalog, shows a card per theme, and downloads a pack
 * (wallpaper, two short videos, two stills, theme.json) into private storage when the user taps Download.
 *
 * Safety: ids and file names from the catalog are validated, a pack must match its SHA-256 and a size cap, and only
 * the six expected file names are extracted from the zip, so a pack cannot write anywhere else.
 */
internal object HzThemeStore {
    /** Where the catalog and packs are hosted. Change this when the themes move to another branch or host. */
    const val BASE_URL = "https://raw.githubusercontent.com/dvaustria741-a11y/HorizonR-Mobile/launcher-ui-desktop/themes/"

    private const val PREFS = "horizon_ui"
    private const val KEY_ACTIVE = "active_theme"
    private const val MAX_PACK_BYTES = 40L * 1024 * 1024
    private const val MAX_FILE_BYTES = 30L * 1024 * 1024
    private val PACK_FILES = setOf("theme.json", "wall.jpg", "hero.jpg", "portrait.jpg", "hero.mp4", "portrait.mp4")
    private val SAFE_ID = Regex("[a-z0-9_-]{1,32}")
    private val SAFE_NAME = Regex("[A-Za-z0-9._-]{1,64}")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()

    /** Download progress 0..1 per theme id; present only while a download runs. */
    val downloads = mutableStateMapOf<String, Float>()
    var installed by mutableStateOf<Set<String>>(emptySet())
        private set
    var catalog by mutableStateOf<List<HzCatalogEntry>?>(null)
        private set
    var catalogFailed by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)

    private fun dir(ctx: Context): File = File(ctx.filesDir, "themes").apply { mkdirs() }

    fun refreshInstalled(ctx: Context) {
        installed = dir(ctx).listFiles()
            ?.filter { it.isDirectory && SAFE_ID.matches(it.name) && loadInstalled(ctx, it.name) != null }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
    }

    private fun parseColor(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

    fun loadInstalled(ctx: Context, id: String): HzActiveTheme? = runCatching {
        require(SAFE_ID.matches(id))
        val d = File(dir(ctx), id)
        val files = PACK_FILES.associateWith { File(d, it) }
        if (files.values.any { !it.isFile }) return@runCatching null
        val meta = JSONObject(files.getValue("theme.json").readText())
        HzActiveTheme(
            id = id,
            name = meta.getString("name"),
            colors = HzThemeColors(
                violet = parseColor(meta.getString("violet")),
                accent = parseColor(meta.getString("accent")),
                accent2 = parseColor(meta.getString("accent2")),
                background = parseColor(meta.getString("background"))
            ),
            assets = HzThemeAssets(
                wall = files.getValue("wall.jpg"),
                hero = files.getValue("hero.mp4"),
                portrait = files.getValue("portrait.mp4"),
                heroStill = files.getValue("hero.jpg"),
                portraitStill = files.getValue("portrait.jpg")
            )
        )
    }.getOrNull()

    /** Called once at start: puts the saved theme back, or Galaxy when it is gone or unreadable. */
    fun restoreActive(ctx: Context) {
        refreshInstalled(ctx)
        val id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE, null)
        HzThemeState.active = id?.takeIf { it != HzActiveTheme.BUILT_IN_ID }?.let { loadInstalled(ctx, it) } ?: HzActiveTheme.Galaxy
    }

    fun apply(ctx: Context, theme: HzActiveTheme) {
        HzThemeState.active = theme
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACTIVE, theme.id).apply()
    }

    fun applyInstalled(ctx: Context, id: String) {
        val t = loadInstalled(ctx, id)
        if (t == null) lastError = "That theme is damaged. Download it again." else apply(ctx, t)
    }

    fun remove(ctx: Context, id: String) {
        if (HzThemeState.active.id == id) apply(ctx, HzActiveTheme.Galaxy)
        if (SAFE_ID.matches(id)) File(dir(ctx), id).deleteRecursively()
        refreshInstalled(ctx)
    }

    fun loadCatalog(ctx: Context) {
        val app = ctx.applicationContext
        catalogFailed = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = httpGetBytes(BASE_URL + "catalog.json", 200_000).decodeToString()
                    val parsed = parseCatalog(text)
                    File(dir(app), "catalog.json").writeText(text)
                    parsed
                }.recoverCatching { first ->
                    val cached = File(dir(app), "catalog.json")
                    if (cached.isFile) parseCatalog(cached.readText()) else throw first
                }
            }
            result.onSuccess { catalog = it }.onFailure { catalog = emptyList(); catalogFailed = true }
        }
    }

    private fun parseCatalog(text: String): List<HzCatalogEntry> {
        val arr = JSONObject(text).getJSONArray("themes")
        val out = ArrayList<HzCatalogEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.getString("id")
            val pack = o.getString("pack")
            val thumb = o.getString("thumb")
            if (!SAFE_ID.matches(id) || id == HzActiveTheme.BUILT_IN_ID || !SAFE_NAME.matches(pack) || !SAFE_NAME.matches(thumb)) continue
            val size = o.getLong("size")
            if (size <= 0 || size > MAX_PACK_BYTES) continue
            out += HzCatalogEntry(
                id = id,
                name = o.getString("name"),
                tagline = o.optString("tagline", ""),
                colors = HzThemeColors(
                    violet = parseColor(o.getString("violet")),
                    accent = parseColor(o.getString("accent")),
                    accent2 = parseColor(o.getString("accent2")),
                    background = parseColor(o.getString("background"))
                ),
                pack = pack,
                thumb = thumb,
                size = size,
                sha256 = o.getString("sha256").lowercase()
            )
        }
        return out
    }

    fun startDownload(ctx: Context, entry: HzCatalogEntry) {
        if (jobs.containsKey(entry.id)) return
        val app = ctx.applicationContext
        lastError = null
        downloads[entry.id] = 0f
        jobs[entry.id] = scope.launch {
            try {
                var lastPercent = -1
                withContext(Dispatchers.IO) {
                    downloadPack(app, entry) { p ->
                        val percent = (p * 100).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            downloads[entry.id] = p
                        }
                    }
                }
                refreshInstalled(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "Couldn't download ${entry.name}: ${e.message ?: "unknown error"}"
            } finally {
                downloads.remove(entry.id)
                jobs.remove(entry.id)
            }
        }
    }

    fun cancelDownload(id: String) {
        jobs[id]?.cancel()
    }

    private suspend fun downloadPack(ctx: Context, e: HzCatalogEntry, onProgress: (Float) -> Unit) {
        val tmpZip = File(ctx.cacheDir, "theme-${e.id}.zip.part")
        val staging = File(dir(ctx), ".staging-${e.id}")
        try {
            staging.deleteRecursively()
            staging.mkdirs()
            val conn = (URL(BASE_URL + e.pack).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode != 200) error("server answered ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: e.size
                if (total > MAX_PACK_BYTES) error("pack is too large")
                val md = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    tmpZip.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            md.update(buf, 0, n)
                            done += n
                            if (done > MAX_PACK_BYTES) error("pack is too large")
                            onProgress((done.toFloat() / total).coerceIn(0f, 1f) * 0.92f)
                        }
                    }
                }
                val sha = md.digest().joinToString("") { "%02x".format(it) }
                if (sha != e.sha256) error("checksum does not match")
            } finally {
                conn.disconnect()
            }

            ZipInputStream(tmpZip.inputStream().buffered()).use { zin ->
                var entry = zin.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!entry.isDirectory && name in PACK_FILES) {
                        var written = 0L
                        File(staging, name).outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = zin.read(buf)
                                if (n < 0) break
                                written += n
                                if (written > MAX_FILE_BYTES) error("$name is too large")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    zin.closeEntry()
                    entry = zin.nextEntry
                }
            }
            for (n in PACK_FILES) if (!File(staging, n).isFile) error("pack is missing $n")
            val target = File(dir(ctx), e.id)
            target.deleteRecursively()
            if (!staging.renameTo(target)) error("could not install the pack")
            onProgress(1f)
        } finally {
            tmpZip.delete()
            staging.deleteRecursively()
        }
    }

    /** Catalog thumbnail, cached in the app cache; null when offline and not cached yet. */
    suspend fun loadThumb(ctx: Context, e: HzCatalogEntry): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(ctx.cacheDir, "theme-thumb-${e.id}-${e.sha256.take(8)}.jpg")
            if (!f.isFile) f.writeBytes(httpGetBytes(BASE_URL + e.thumb, 400_000))
            BitmapFactory.decodeFile(f.path)?.asImageBitmap()
        }.getOrNull()
    }

    private fun httpGetBytes(url: String, maxBytes: Int): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode != 200) error("server answered ${conn.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) error("response is too large")
                }
            }
            return out.toByteArray()
        } finally {
            conn.disconnect()
        }
    }
}
