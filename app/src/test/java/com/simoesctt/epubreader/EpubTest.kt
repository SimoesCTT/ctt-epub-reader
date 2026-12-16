package com.simoesctt.epubreader

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubTest {
    @Test fun resolvePaths() {
        assertEquals("OEBPS/ch1.xhtml", Epub.resolve("OEBPS", "ch1.xhtml"))
        assertEquals("OEBPS/Text/ch1.xhtml", Epub.resolve("OEBPS", "Text/ch1.xhtml"))
        assertEquals("OEBPS/images/a.png", Epub.resolve("OEBPS/Text", "../images/a.png"))
        assertEquals("OEBPS/ch1.xhtml#s2", Epub.resolve("OEBPS", "ch1.xhtml#s2"))
        assertEquals("OEBPS/my chapter.xhtml", Epub.resolve("OEBPS", "my%20chapter.xhtml"))
    }

    @Test fun mimeTypes() {
        assertEquals("image/jpeg", Epub.mimeFor("a/b.JPG"))
        assertEquals("text/css", Epub.mimeFor("style.css"))
        assertEquals("application/octet-stream", Epub.mimeFor("x.bin"))
    }

    @Test fun opensEpub3WithNav() {
        val f = File.createTempFile("test", ".epub")
        ZipOutputStream(f.outputStream()).use { z ->
            fun add(name: String, body: String) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry()
            }
            add("mimetype", "application/epub+zip")
            add("META-INF/container.xml",
                """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""")
            add("OEBPS/content.opf", """
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Test Book</dc:title><dc:creator>An Author</dc:creator><dc:language>en</dc:language>
                </metadata>
                <manifest>
                <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                </manifest>
                <spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""")
            add("OEBPS/nav.xhtml",
                """<html xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c1.xhtml">One</a></li><li><a href="c2.xhtml#x">Two</a></li></ol></nav></body></html>""")
            add("OEBPS/c1.xhtml", "<html><body><script>alert(1)</script><p>Hello</p></body></html>")
            add("OEBPS/c2.xhtml", "<html><body><p>World</p></body></html>")
        }
        val book = Epub.open(f)
        assertEquals("Test Book", book.title)
        assertEquals("An Author", book.author)
        assertEquals(2, book.chapterCount)
        assertEquals(listOf("One", "Two"), book.toc.map { it.title })
        assertEquals("x", book.toc[1].fragment)
        assertTrue(!Epub.readChapterHtml(book, 0).contains("alert"))
        f.delete()
    }
}
