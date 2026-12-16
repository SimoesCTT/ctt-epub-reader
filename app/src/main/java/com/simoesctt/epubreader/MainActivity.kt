package com.simoesctt.epubreader

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val Ink = Color(0xFF0A0C10)
val Gold = Color(0xFFFFC400)
val Paper = Color(0xFFF7F3EA)

data class LibraryBook(val id: String, val file: File, val book: EpubBook)
data class Bookmark(val spineIndex: Int, val scroll: Float, val label: String)

enum class ReaderTheme(val bg: String, val fg: String, val label: String) {
    LIGHT("#FFFFFF", "#1A1A1A", "Light"),
    SEPIA("#F7F3EA", "#3B2F23", "Sepia"),
    DARK("#0A0C10", "#E8E4D8", "Dark"),
}

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("ctt_epub_reader", Context.MODE_PRIVATE)
    val booksDir = File(context.filesDir, "books").apply { mkdirs() }

    fun progress(id: String): Pair<Int, Float> =
        prefs.getInt("spine_$id", 0) to prefs.getFloat("scroll_$id", 0f)

    fun saveProgress(id: String, spine: Int, scroll: Float) {
        prefs.edit().putInt("spine_$id", spine).putFloat("scroll_$id", scroll).apply()
    }

    fun bookmarks(id: String): List<Bookmark> =
        prefs.getStringSet("bm_$id", emptySet()).orEmpty().mapNotNull { s ->
            val p = s.split("|", limit = 3)
            if (p.size == 3) Bookmark(p[0].toIntOrNull() ?: return@mapNotNull null,
                p[1].toFloatOrNull() ?: 0f, p[2]) else null
        }.sortedBy { it.spineIndex }

    fun addBookmark(id: String, bm: Bookmark) {
        val set = prefs.getStringSet("bm_$id", emptySet()).orEmpty().toMutableSet()
        set.add("${bm.spineIndex}|${bm.scroll}|${bm.label}")
        prefs.edit().putStringSet("bm_$id", set).apply()
    }

    fun removeBookmark(id: String, bm: Bookmark) {
        val set = prefs.getStringSet("bm_$id", emptySet()).orEmpty().toMutableSet()
        set.remove("${bm.spineIndex}|${bm.scroll}|${bm.label}")
        prefs.edit().putStringSet("bm_$id", set).apply()
    }

    fun deleteBook(lb: LibraryBook) {
        lb.file.delete()
        prefs.edit().remove("spine_${lb.id}").remove("scroll_${lb.id}").remove("bm_${lb.id}").apply()
    }

    var fontSize: Int
        get() = prefs.getInt("font_size", 19)
        set(v) = prefs.edit().putInt("font_size", v).apply()
    var lineSpacing: Float
        get() = prefs.getFloat("line_spacing", 1.55f)
        set(v) = prefs.edit().putFloat("line_spacing", v).apply()
    var theme: ReaderTheme
        get() = runCatching { ReaderTheme.valueOf(prefs.getString("theme", "SEPIA")!!) }.getOrDefault(ReaderTheme.SEPIA)
        set(v) = prefs.edit().putString("theme", v.name).apply()
    var serif: Boolean
        get() = prefs.getBoolean("serif", true)
        set(v) = prefs.edit().putBoolean("serif", v).apply()
}

suspend fun importEpub(context: Context, store: Store, uri: Uri): LibraryBook =
    withContext(Dispatchers.IO) {
        val tmp = File(store.booksDir, "importing.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    digest.update(buf, 0, n); out.write(buf, 0, n)
                }
            }
        } ?: throw IllegalArgumentException("Could not open that file")
        val id = digest.digest().joinToString("") { "%02x".format(it) }.take(16)
        val dest = File(store.booksDir, "$id.epub")
        if (dest.exists()) tmp.delete() else tmp.renameTo(dest)
        val book = Epub.open(dest)
        LibraryBook(id, dest, book)
    }

suspend fun loadLibrary(store: Store): List<LibraryBook> = withContext(Dispatchers.IO) {
    store.booksDir.listFiles { f -> f.extension == "epub" }.orEmpty().mapNotNull { f ->
        runCatching { LibraryBook(f.nameWithoutExtension, f, Epub.open(f)) }.getOrNull()
    }.sortedBy { it.book.title.lowercase() }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        val incoming: Uri? = intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Gold, onPrimary = Ink, background = Ink, surface = Color(0xFF14181F),
                onBackground = Paper, onSurface = Paper,
            )) {
                Surface(Modifier.fillMaxSize(), color = Ink) {
                    App(store, incoming)
                }
            }
        }
    }
}

@Composable
fun App(store: Store, incoming: Uri?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<List<LibraryBook>>(emptyList()) }
    var reading by remember { mutableStateOf<LibraryBook?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun refresh() { scope.launch { library = loadLibrary(store) } }

    LaunchedEffect(Unit) {
        // First run: install the bundled sample so the reader works instantly.
        if (store.booksDir.listFiles { f -> f.extension == "epub" }.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val dest = File(store.booksDir, "sample.epub")
                    context.assets.open("sample.epub").use { input ->
                        dest.outputStream().use { input.copyTo(it) }
                    }
                }
            }
        }
        refresh()
        if (incoming != null) {
            busy = true
            runCatching { importEpub(context, store, incoming) }
                .onSuccess { refresh(); reading = it }
                .onFailure { Toast.makeText(context, "Could not open: ${it.message}", Toast.LENGTH_LONG).show() }
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching { importEpub(context, store, uri) }
                    .onSuccess { refresh(); reading = it }
                    .onFailure { Toast.makeText(context, "Could not open: ${it.message}", Toast.LENGTH_LONG).show() }
                busy = false
            }
        }
    }

    val current = reading
    if (current != null) {
        ReaderScreen(store, current, onBack = { reading = null; refresh() })
    } else {
        LibraryScreen(
            store = store, library = library, busy = busy,
            onOpen = { reading = it },
            onAdd = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream", "*/*")) },
            onDelete = { store.deleteBook(it); refresh() },
        )
    }
}

@Composable
fun LibraryScreen(
    store: Store, library: List<LibraryBook>, busy: Boolean,
    onOpen: (LibraryBook) -> Unit, onAdd: () -> Unit, onDelete: (LibraryBook) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf<LibraryBook?>(null) }
    Scaffold(
        containerColor = Ink,
        topBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text("CTT EPUB READER", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                Text("Your library", color = Paper, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("Offline. No account, no ads, no tracking. Handles very large books chapter by chapter.",
                    color = Paper.copy(alpha = 0.65f), fontSize = 13.sp)
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, containerColor = Gold, contentColor = Ink) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add EPUB")
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Gold)
            else if (library.isEmpty()) {
                Text("No books yet. Tap Add EPUB and pick a .epub file.",
                    Modifier.align(Alignment.Center).padding(32.dp), color = Paper.copy(alpha = 0.7f))
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(library, key = { it.id }) { lb ->
                        val (spine, _) = store.progress(lb.id)
                        val pct = if (lb.book.chapterCount > 0) (spine * 100 / lb.book.chapterCount) else 0
                        Card(
                            Modifier.fillMaxWidth().clickable { onOpen(lb) },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF14181F)),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                CoverThumb(lb)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(lb.book.title, color = Paper, fontWeight = FontWeight.Bold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(lb.book.author, color = Paper.copy(alpha = 0.65f), fontSize = 13.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { pct / 100f },
                                        color = Gold, trackColor = Color(0xFF2A3038),
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                    )
                                    Text("${lb.book.chapterCount} chapters · $pct% read" +
                                        if (lb.book.hasDrm) " · DRM-protected (may not open)" else "",
                                        color = Paper.copy(alpha = 0.55f), fontSize = 12.sp)
                                }
                                IconButton(onClick = { confirmDelete = lb }) {
                                    Icon(Icons.Default.Delete, "Remove", tint = Paper.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    confirmDelete?.let { lb ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove book?") },
            text = { Text("\"${lb.book.title}\" will be removed from the reader. Your original file is untouched.") },
            confirmButton = { TextButton(onClick = { onDelete(lb); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Keep") } },
        )
    }
}

@Composable
fun CoverThumb(lb: LibraryBook) {
    val bitmap = remember(lb.id) {
        lb.book.coverPath?.let { path ->
            runCatching {
                val bytes = Epub.readEntry(lb.file, path) ?: return@runCatching null
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.size(54.dp, 80.dp).clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(54.dp, 80.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232A33)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MenuBook, null, tint = Gold)
        }
    }
}
