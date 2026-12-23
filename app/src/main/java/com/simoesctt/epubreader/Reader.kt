package com.simoesctt.epubreader

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun readerCss(store: Store): String {
    val t = store.theme
    val family = if (store.serif) "Georgia, 'Times New Roman', serif" else "Roboto, Helvetica, Arial, sans-serif"
    return """
    (function(){
      // Many EPUBs ship a viewport that forbids scaling
      // (user-scalable=no / maximum-scale=1), which kills pinch zoom.
      // Force a zoomable viewport; only touch it when it differs so
      // re-injecting reader CSS never resets the reader's zoom.
      var m=document.querySelector('meta[name="viewport"]');
      if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}
      var vc='width=device-width, initial-scale=1, minimum-scale=0.5, maximum-scale=5, user-scalable=yes';
      if(m.getAttribute('content')!==vc){m.setAttribute('content',vc);}
      var s=document.getElementById('ctt-style');
      if(!s){s=document.createElement('style');s.id='ctt-style';document.head.appendChild(s);}
      s.textContent = 'html,body{background:${t.bg} !important;color:${t.fg} !important;}'
        + 'body{font-family:$family !important;font-size:${store.fontSize}px !important;'
        + 'line-height:${store.lineSpacing} !important;padding:18px 20px 60px 20px !important;'
        + 'margin:0 auto !important;max-width:42em !important;text-align:justify;}'
        + 'p,li,td,th,div,span,section,article,blockquote,pre,code{font-size:inherit !important;line-height:inherit !important;color:${t.fg} !important;background:transparent !important;background-color:transparent !important;}'
        + 'h1,h2,h3,h4,h5,h6{text-align:center;line-height:1.3;color:${t.fg} !important;background:transparent !important;}'
        + 'a{color:#B8860B !important;text-decoration:none;}'
        + 'sup{color:#B8860B;font-size:0.68em;}'
        + 'img,svg{max-width:100% !important;height:auto !important;}'
        + 'table{max-width:100%;border-collapse:collapse;} td,th{padding:4px;}';
    })();
    """.trimIndent()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(store: Store, lb: LibraryBook, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val book = lb.book
    var spine by remember { mutableIntStateOf(store.progress(lb.id).first.coerceIn(0, book.chapterCount - 1)) }
    var pendingScroll by remember { mutableFloatStateOf(store.progress(lb.id).second) }
    var pendingFragment by remember { mutableStateOf<String?>(null) }
    var showToc by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchInfo by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // Last pinch/double-tap zoom, re-applied on each new chapter so the
    // reader does not have to zoom in again at every chapter break.
    var savedScale by remember { mutableFloatStateOf(0f) }
    var bookmarks by remember { mutableStateOf(store.bookmarks(lb.id)) }
    // Settings state so changes recompose and re-inject CSS.
    var fontSize by remember { mutableIntStateOf(store.fontSize) }
    var lineSpacing by remember { mutableFloatStateOf(store.lineSpacing) }
    var theme by remember { mutableStateOf(store.theme) }
    var serif by remember { mutableStateOf(store.serif) }

    val chapterTitle = book.toc.lastOrNull { it.spineIndex <= spine }?.title
        ?: "Chapter ${spine + 1}"
    val pct = (spine * 100 / book.chapterCount.coerceAtLeast(1))

    fun goTo(index: Int, scroll: Float = 0f, fragment: String? = null) {
        spine = index.coerceIn(0, book.chapterCount - 1)
        pendingScroll = scroll
        pendingFragment = fragment
    }

    LaunchedEffect(spine) {
        val wv = webView ?: return@LaunchedEffect
        val html = withContext(Dispatchers.IO) { Epub.readChapterHtml(book, spine) }
        val dir = book.spinePaths[spine].substringBeforeLast('/', "")
        val base = "https://epub.local/" + if (dir.isEmpty()) "" else "$dir/"
        wv.loadDataWithBaseURL(base, html, "text/html", "utf-8", null)
        store.saveProgress(lb.id, spine, pendingScroll)
    }
    LaunchedEffect(fontSize, lineSpacing, theme, serif) {
        webView?.evaluateJavascript(readerCss(store), null)
    }

    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink, titleContentColor = Paper),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Library", tint = Paper)
                    }
                },
                title = {
                    Column {
                        Text(book.title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(chapterTitle, fontSize = 12.sp, color = Gold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        theme = if (theme == ReaderTheme.DARK) ReaderTheme.SEPIA else ReaderTheme.DARK
                        store.theme = theme
                        webView?.setBackgroundColor(android.graphics.Color.parseColor(theme.bg))
                    }) {
                        Icon(if (theme == ReaderTheme.DARK) Icons.Default.LightMode else Icons.Default.DarkMode,
                            if (theme == ReaderTheme.DARK) "Night mode on" else "Night mode", tint = Gold)
                    }
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Default.Search, "Search chapter", tint = Paper)
                    }
                    IconButton(onClick = { showToc = true }) {
                        Icon(Icons.AutoMirrored.Filled.List, "Contents", tint = Paper)
                    }
                    IconButton(onClick = {
                        val wv = webView
                        val frac = if (wv != null && wv.contentHeight > 0)
                            (wv.scrollY.toFloat() / (wv.contentHeight * wv.scale)).coerceIn(0f, 1f) else 0f
                        store.addBookmark(lb.id, Bookmark(spine, frac, chapterTitle))
                        bookmarks = store.bookmarks(lb.id)
                        Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Default.BookmarkAdd, "Bookmark", tint = Paper) }
                    IconButton(onClick = { showBookmarks = true }) {
                        Icon(Icons.Default.Bookmarks, "Bookmarks", tint = Paper)
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.TextFields, "Reading settings", tint = Paper)
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                if (showSearch) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = searchQuery, onValueChange = { searchQuery = it },
                            placeholder = { Text("Search this chapter") },
                            singleLine = true, modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            val wv = webView ?: return@IconButton
                            wv.setFindListener { active, total, done ->
                                if (done) searchInfo = if (total == 0) "No matches" else "${active + 1} of $total"
                            }
                            wv.findAllAsync(searchQuery)
                        }) { Icon(Icons.Default.Search, "Find", tint = Gold) }
                        IconButton(onClick = { webView?.findNext(false) }) {
                            Icon(Icons.Default.KeyboardArrowUp, "Previous match", tint = Paper)
                        }
                        IconButton(onClick = { webView?.findNext(true) }) {
                            Icon(Icons.Default.KeyboardArrowDown, "Next match", tint = Paper)
                        }
                    }
                    if (searchInfo.isNotEmpty()) Text(searchInfo, color = Paper.copy(alpha = 0.7f), fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { goTo(spine - 1) }, enabled = spine > 0) {
                        Icon(Icons.Default.ChevronLeft, "Previous chapter", tint = Paper)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Slider(
                            value = spine.toFloat(),
                            onValueChange = { goTo(it.toInt()) },
                            valueRange = 0f..(book.chapterCount - 1).toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold),
                        )
                        Text("Chapter ${spine + 1} of ${book.chapterCount} · $pct%",
                            color = Paper.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    IconButton(onClick = { goTo(spine + 1) }, enabled = spine < book.chapterCount - 1) {
                        Icon(Icons.Default.ChevronRight, "Next chapter", tint = Paper)
                    }
                }
            }
        },
    ) { pad ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(pad),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    // Pinch + double-tap zoom. builtInZoomControls must be
                    // true for the gestures to work at all; the on-screen
                    // +/- buttons stay hidden.
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.textZoom = 100
                    setBackgroundColor(android.graphics.Color.parseColor(store.theme.bg))
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val url = request.url
                            if (url.host == "epub.local") {
                                val path = Uri.decode(url.path.orEmpty().trimStart('/'))
                                val bytes = Epub.readEntry(book.file, path)
                                return if (bytes != null)
                                    WebResourceResponse(Epub.mimeFor(path), "utf-8", ByteArrayInputStream(bytes))
                                else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            // No network in the reader: block remote subresources.
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            if (url.host == "epub.local") {
                                val path = Uri.decode(url.path.orEmpty().trimStart('/'))
                                val idx = book.spinePaths.indexOf(path)
                                if (idx >= 0) { goTo(idx, 0f, url.fragment); return true }
                                return true
                            }
                            if (url.scheme == "http" || url.scheme == "https") {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                                return true
                            }
                            return true
                        }

                        override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                            super.onScaleChanged(view, oldScale, newScale)
                            if (newScale > 0f) savedScale = newScale
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            view.evaluateJavascript(readerCss(store)) {
                                // Restore the reader's pinch zoom on the new
                                // chapter before restoring scroll position.
                                val target = savedScale
                                val current = view.scale
                                if (target > 0f && current > 0f &&
                                    kotlin.math.abs(target - current) > 0.01f) {
                                    view.zoomBy(target / current)
                                }
                                val frag = pendingFragment
                                if (frag != null) {
                                    view.evaluateJavascript(
                                        "var e=document.getElementById('$frag')||document.getElementsByName('$frag')[0];" +
                                        "if(e){e.scrollIntoView();}", null)
                                    pendingFragment = null
                                } else if (pendingScroll > 0f) {
                                    view.postDelayed({
                                        val maxY = (view.contentHeight * view.scale - view.height).toInt()
                                        if (maxY > 0) view.scrollTo(0, (pendingScroll * maxY).toInt())
                                    }, 120)
                                }
                            }
                        }
                    }
                    setOnScrollChangeListener { _, _, scrollY, _, _ ->
                        if (contentHeight > 0) {
                            val maxY = contentHeight * scale - height
                            if (maxY > 0) store.saveProgress(lb.id, spine, (scrollY / maxY).coerceIn(0f, 1f))
                        }
                    }
                    webView = this
                }
            },
        )
    }

    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false }, containerColor = Color(0xFF14181F)) {
            Text("Contents", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                LazyColumn {
                    items(book.toc) { entry ->
                        TextButton(onClick = { goTo(entry.spineIndex, 0f, entry.fragment); showToc = false },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(entry.title, color = if (entry.spineIndex == spine) Gold else Paper,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    if (showBookmarks) {
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }, containerColor = Color(0xFF14181F)) {
            Text("Bookmarks", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (bookmarks.isEmpty()) {
                Text("No bookmarks yet. Tap the bookmark icon while reading.",
                    color = Paper.copy(alpha = 0.7f), modifier = Modifier.padding(20.dp))
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    items(bookmarks) { bm ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { goTo(bm.spineIndex, bm.scroll); showBookmarks = false },
                                modifier = Modifier.weight(1f)) {
                                Text("${bm.label} · chapter ${bm.spineIndex + 1}",
                                    color = Paper, modifier = Modifier.fillMaxWidth())
                            }
                            IconButton(onClick = {
                                store.removeBookmark(lb.id, bm); bookmarks = store.bookmarks(lb.id)
                            }) { Icon(Icons.Default.Delete, "Delete bookmark", tint = Paper.copy(alpha = 0.5f)) }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }, containerColor = Color(0xFF14181F)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Reading settings", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text("Pinch or double-tap the page to zoom in and out.",
                    color = Paper.copy(alpha = 0.7f), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Text("Font size: $fontSize", color = Paper)
                Slider(value = fontSize.toFloat(), onValueChange = {
                    fontSize = it.toInt(); store.fontSize = fontSize
                }, valueRange = 14f..30f, steps = 15,
                    colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold))
                Text("Line spacing: ${"%.2f".format(lineSpacing)}", color = Paper)
                Slider(value = lineSpacing, onValueChange = {
                    lineSpacing = it; store.lineSpacing = it
                }, valueRange = 1.2f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Serif font", color = Paper, modifier = Modifier.weight(1f))
                    Switch(checked = serif, onCheckedChange = { serif = it; store.serif = it })
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderTheme.entries.forEach { t ->
                        FilterChip(
                            selected = theme == t,
                            onClick = { theme = t; store.theme = t
                                webView?.setBackgroundColor(android.graphics.Color.parseColor(t.bg)) },
                            label = { Text(t.label) },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
