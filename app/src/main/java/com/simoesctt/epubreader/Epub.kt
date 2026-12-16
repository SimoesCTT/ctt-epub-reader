package com.simoesctt.epubreader

import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Minimal, dependency-free EPUB 2/3 parser. Reads straight from the zip:
 *  container.xml -> OPF -> manifest/spine, nav document or NCX for the TOC.
 *  Nothing is extracted to disk, so a 25 MB / 10-million-word book opens
 *  chapter by chapter without unpacking. */
data class TocEntry(val title: String, val spineIndex: Int, val fragment: String?)

data class EpubBook(
    val file: File,
    val title: String,
    val author: String,
    val language: String,
    val identifier: String,
    val spinePaths: List<String>,
    val toc: List<TocEntry>,
    val coverPath: String?,
    val hasDrm: Boolean,
) {
    val chapterCount: Int get() = spinePaths.size
}

object Epub {
    fun open(file: File): EpubBook {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")
                ?: throw IllegalArgumentException("Not an EPUB: META-INF/container.xml missing")
            val containerDoc = parseXml(zip.getInputStream(container).readBytes())
            val rootFile = containerDoc.getElementsByTagName("rootfile").item(0) as? Element
                ?: throw IllegalArgumentException("Not an EPUB: no rootfile in container.xml")
            val opfPath = rootFile.getAttribute("full-path")
            val opfEntry = zip.getEntry(opfPath)
                ?: throw IllegalArgumentException("EPUB package document missing: $opfPath")
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opf = parseXml(zip.getInputStream(opfEntry).readBytes())

            fun dc(tag: String): String =
                opf.getElementsByTagNameNS("*", tag).item(0)?.textContent?.trim().orEmpty()

            val manifest = mutableMapOf<String, Triple<String, String, String>>() // id -> href, media-type, properties
            val items = opf.getElementsByTagName("item")
            for (i in 0 until items.length) {
                val el = items.item(i) as Element
                manifest[el.getAttribute("id")] = Triple(
                    resolve(opfDir, el.getAttribute("href")),
                    el.getAttribute("media-type"),
                    el.getAttribute("properties"),
                )
            }
            var coverId: String? = null
            val metas = opf.getElementsByTagName("meta")
            for (i in 0 until metas.length) {
                val el = metas.item(i) as Element
                if (el.getAttribute("name") == "cover") coverId = el.getAttribute("content")
            }
            val coverPath = manifest.entries.firstOrNull { it.value.third.contains("cover-image") }?.value?.first
                ?: coverId?.let { manifest[it]?.first }

            val spineEl = opf.getElementsByTagName("spine").item(0) as? Element
            val ncxId = spineEl?.getAttribute("toc")?.takeIf { it.isNotEmpty() }
            val spinePaths = mutableListOf<String>()
            val refs = opf.getElementsByTagName("itemref")
            for (i in 0 until refs.length) {
                val el = refs.item(i) as Element
                if (el.getAttribute("linear") == "no") continue
                manifest[el.getAttribute("idref")]?.let { spinePaths.add(it.first) }
            }
            require(spinePaths.isNotEmpty()) { "EPUB has an empty spine" }

            val navPath = manifest.values.firstOrNull { it.third.split(' ').contains("nav") }?.first
            val toc = when {
                navPath != null -> parseNav(zip, navPath, spinePaths)
                ncxId != null && manifest[ncxId] != null -> parseNcx(zip, manifest[ncxId]!!.first, spinePaths)
                else -> spinePaths.mapIndexed { idx, _ -> TocEntry("Chapter ${idx + 1}", idx, null) }
            }.ifEmpty { spinePaths.mapIndexed { idx, _ -> TocEntry("Chapter ${idx + 1}", idx, null) } }

            return EpubBook(
                file = file,
                title = dc("title").ifEmpty { file.nameWithoutExtension },
                author = dc("creator").ifEmpty { "Unknown author" },
                language = dc("language"),
                identifier = dc("identifier"),
                spinePaths = spinePaths,
                toc = toc,
                coverPath = coverPath,
                hasDrm = zip.getEntry("META-INF/encryption.xml") != null,
            )
        }
    }

    fun readEntry(file: File, path: String): ByteArray? =
        ZipFile(file).use { zip -> zip.getEntry(path)?.let { zip.getInputStream(it).readBytes() } }

    fun readChapterHtml(book: EpubBook, spineIndex: Int): String {
        val path = book.spinePaths[spineIndex]
        val bytes = readEntry(book.file, path) ?: return "<html><body><p>Chapter missing.</p></body></html>"
        var html = String(bytes, Charsets.UTF_8)
        // Books must never run code in the reader.
        html = html.replace(Regex("(?is)<script.*?</script>"), "")
        html = html.replace(Regex("(?is)<iframe.*?</iframe>"), "")
        return html
    }

    private fun parseNav(zip: ZipFile, navPath: String, spinePaths: List<String>): List<TocEntry> {
        val entry = zip.getEntry(navPath) ?: return emptyList()
        val html = String(zip.getInputStream(entry).readBytes(), Charsets.UTF_8)
        val navDir = navPath.substringBeforeLast('/', "")
        // Prefer the toc nav; fall back to the whole document.
        val tocBlock = Regex("(?is)<nav[^>]*epub:type\\s*=\\s*\"toc\"[^>]*>(.*?)</nav>").find(html)?.groupValues?.get(1) ?: html
        val out = mutableListOf<TocEntry>()
        for (m in Regex("(?is)<a\\s+[^>]*href\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</a>").findAll(tocBlock)) {
            val href = m.groupValues[1]
            val title = stripTags(m.groupValues[2])
            if (title.isEmpty() || href.startsWith("http")) continue
            val (path, frag) = splitFragment(resolve(navDir, href))
            val idx = spinePaths.indexOf(path)
            if (idx >= 0) out.add(TocEntry(title, idx, frag))
        }
        return out
    }

    private fun parseNcx(zip: ZipFile, ncxPath: String, spinePaths: List<String>): List<TocEntry> {
        val entry = zip.getEntry(ncxPath) ?: return emptyList()
        val doc = parseXml(zip.getInputStream(entry).readBytes())
        val ncxDir = ncxPath.substringBeforeLast('/', "")
        val out = mutableListOf<TocEntry>()
        fun walk(node: Node) {
            if (node is Element && node.localName == "navPoint") {
                val label = node.getElementsByTagNameNS("*", "text").item(0)?.textContent?.trim().orEmpty()
                val src = (node.getElementsByTagNameNS("*", "content").item(0) as? Element)
                    ?.getAttribute("src").orEmpty()
                if (label.isNotEmpty() && src.isNotEmpty()) {
                    val (path, frag) = splitFragment(resolve(ncxDir, src))
                    val idx = spinePaths.indexOf(path)
                    if (idx >= 0) out.add(TocEntry(label, idx, frag))
                }
            }
            val kids = node.childNodes
            for (i in 0 until kids.length) walk(kids.item(i))
        }
        walk(doc.documentElement)
        return out
    }

    private fun parseXml(bytes: ByteArray) =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // XXE hardening: book files are untrusted input.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }.newDocumentBuilder().parse(bytes.inputStream())

    fun stripTags(s: String): String = s
        .replace(Regex("(?is)<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ").trim()

    fun splitFragment(href: String): Pair<String, String?> {
        val i = href.indexOf('#')
        return if (i < 0) href to null else href.substring(0, i) to href.substring(i + 1).ifEmpty { null }
    }

    /** Resolve [href] against [baseDir] inside the zip, normalising . and .. */
    fun resolve(baseDir: String, href: String): String {
        val decoded = runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
        val (pathPart, frag) = splitFragment(decoded)
        if (pathPart.isEmpty()) return if (frag != null) "#$frag" else ""
        val parts = mutableListOf<String>()
        val joined = if (pathPart.startsWith("/")) pathPart.trimStart('/')
                     else if (baseDir.isEmpty()) pathPart else "$baseDir/$pathPart"
        for (p in joined.split('/')) {
            when (p) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(p)
            }
        }
        val resolved = parts.joinToString("/")
        return if (frag != null) "$resolved#$frag" else resolved
    }

    fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "xhtml", "html", "htm" -> "text/html"
        "css" -> "text/css"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "mp3" -> "audio/mpeg"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }
}
