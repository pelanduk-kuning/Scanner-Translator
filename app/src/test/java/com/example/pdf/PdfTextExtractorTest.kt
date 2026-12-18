package com.example.pdf

import com.example.model.TextFontStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PdfTextExtractorTest {

    @Test
    fun extractsSelectableTextFromUncompressedDigitalPdf() {
        val stream = """
            BT
            /F1 16 Tf
            1 0 0 1 54 760 Tm
            (Annual Architecture Review 2026) Tj
            ET
            BT
            /F2 11 Tf
            1 0 0 1 54 710 Tm
            (During the fourth quarter, PT Nusantara Tech deployed Quantum Core v4 across Jakarta.) Tj
            ET
        """.trimIndent()

        val pdf = buildMinimalPdf(
            fontObjects = """
                4 0 obj
                << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>
                endobj
                5 0 obj
                << /Type /Font /Subtype /Type1 /BaseFont /Times-Roman >>
                endobj
            """.trimIndent(),
            fontResources = "<< /F1 4 0 R /F2 5 0 R >>",
            contentStreamBytes = stream.toByteArray(Charsets.ISO_8859_1),
            compressed = false
        )

        val extracted = PdfTextExtractor.extractPageTextFromBytes(pdf, pageIndex = 0)
        assertTrue("Digital PDF should be detected as having selectable text", extracted.hasSelectableText)
        assertEquals(2, extracted.blocks.size)

        val heading = extracted.blocks[0]
        assertTrue(heading.text.contains("Annual Architecture Review 2026"))
        assertTrue(heading.isBold)
        assertEquals(TextFontStyle.SANS, heading.fontStyle)
        assertTrue(heading.yMin in 50f..150f)

        val body = extracted.blocks[1]
        assertTrue(body.text.contains("PT Nusantara Tech"))
        assertEquals(TextFontStyle.SERIF, body.fontStyle)
        assertTrue(body.yMin > heading.yMin)
    }

    @Test
    fun extractsSelectableTextFromFlateCompressedPdfWithToUnicodeCMap() {
        val cmap = """
            /CIDInit /ProcSet findresource begin
            12 dict begin
            begincmap
            1 begincodespacerange
            <0000> <FFFF>
            endcodespacerange
            3 beginbfchar
            <0001> <0048>
            <0002> <0065>
            <0003> <006C>
            endbfchar
            1 beginbfrange
            <0004> <0006> <006F>
            endbfrange
            endcmap
        """.trimIndent()

        // <0001 0002 0003 0003 0004> = "Hello" repeated with regular ASCII in literal run
        val content = """
            BT
            /F1 12 Tf
            1 0 0 1 40 720 Tm
            <00010002000300030004> Tj
            0 -20 Td
            (Technical specification report for power distribution system testing.) Tj
            ET
        """.trimIndent()

        val compressedContent = deflate(content.toByteArray(Charsets.ISO_8859_1))
        val compressedCmap = deflate(cmap.toByteArray(Charsets.ISO_8859_1))

        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 6 0 R >>\nendobj\n")
        writeAscii("4 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /Roboto-Regular /ToUnicode 5 0 R >>\nendobj\n")
        writeAscii("5 0 obj\n<< /Length ${compressedCmap.size} /Filter /FlateDecode >>\nstream\n")
        out.write(compressedCmap)
        writeAscii("\nendstream\nendobj\n")
        writeAscii("6 0 obj\n<< /Length ${compressedContent.size} /Filter /FlateDecode >>\nstream\n")
        out.write(compressedContent)
        writeAscii("\nendstream\nendobj\n")
        writeAscii("trailer\n<< /Root 1 0 R >>\n%%EOF\n")

        val extracted = PdfTextExtractor.extractPageTextFromBytes(out.toByteArray(), pageIndex = 0)
        assertTrue("FlateDecode + ToUnicode PDF should be detected as selectable text", extracted.hasSelectableText)
        val joined = extracted.blocks.joinToString(" ") { it.text }
        assertTrue("Should decode ToUnicode CMap text 'Hello', got: $joined", joined.contains("Hello"))
        assertTrue("Should include technical text, got: $joined", joined.contains("Technical specification report"))
    }

    @Test
    fun detectsImageOnlyScannedPdfAsNonSelectable() {
        val scanStream = """
            q
            595 0 0 842 0 0 cm
            /Im0 Do
            Q
        """.trimIndent()

        val pdf = buildMinimalPdf(
            fontObjects = "",
            fontResources = "<< >>",
            contentStreamBytes = scanStream.toByteArray(Charsets.ISO_8859_1),
            compressed = false
        )

        val extracted = PdfTextExtractor.extractPageTextFromBytes(pdf, pageIndex = 0)
        assertFalse("Scanned image-only PDF must fall back to compressed JPEG image pipeline", extracted.hasSelectableText)
        assertTrue(extracted.blocks.isEmpty())
    }

    private fun buildMinimalPdf(
        fontObjects: String,
        fontResources: String,
        contentStreamBytes: ByteArray,
        compressed: Boolean
    ): ByteArray {
        val payload = if (compressed) deflate(contentStreamBytes) else contentStreamBytes
        val filterPart = if (compressed) " /Filter /FlateDecode" else ""
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font $fontResources >> /Contents 6 0 R >>\nendobj\n")
        if (fontObjects.isNotBlank()) {
            writeAscii("$fontObjects\n")
        }
        writeAscii("6 0 obj\n<< /Length ${payload.size}$filterPart >>\nstream\n")
        out.write(payload)
        writeAscii("\nendstream\nendobj\n")
        writeAscii("trailer\n<< /Root 1 0 R >>\n%%EOF\n")
        return out.toByteArray()
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
