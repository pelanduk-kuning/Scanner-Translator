package com.example.pdf

import android.util.Log
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val TAG = "PdfTextExtractor"
private const val MAX_DIRECT_PARSE_BYTES = 35L * 1024L * 1024L
private const val MAX_INFLATED_STREAM_BYTES = 4 * 1024 * 1024

data class ExtractedPdfTextBlock(
    val text: String,
    val yMin: Float,
    val xMin: Float,
    val yMax: Float,
    val xMax: Float,
    val fontStyle: TextFontStyle,
    val isBold: Boolean,
    val isItalic: Boolean,
    val alignment: TextAlignStyle
)

data class ExtractedPdfPageText(
    val pageIndex: Int,
    val hasSelectableText: Boolean,
    val blocks: List<ExtractedPdfTextBlock>,
    val rawCharacterCount: Int
)

/**
 * Pure-Kotlin PDF selectable-text detector and per-page block extractor running on [Dispatchers.IO].
 * Parses standard PDF objects, FlateDecode streams, PDF 1.5+ /ObjStm compressed object streams,
 * and /ToUnicode CMaps to extract readable text with normalized 0..1000 coordinates.
 * Automatically identifies scanned/image-only pages so callers fall back cleanly to compressed JPEG vision.
 */
object PdfTextExtractor {

    private data class CachedDocKey(
        val path: String,
        val lastModified: Long,
        val length: Long
    )

    private class ParsedPdfIndex(
        val objects: Map<Int, String>,
        val rawStreams: Map<Int, ByteArray>,
        val pageObjectIds: List<Int>,
        val inheritedMediaBox: Map<Int, FloatArray>,
        val inheritedResources: Map<Int, String>
    )

    private data class FontMetadata(
        val style: TextFontStyle,
        val isBold: Boolean,
        val isItalic: Boolean,
        val toUnicode: Map<Int, String>,
        val codeByteLength: Int
    )

    private data class RawTextRun(
        val text: String,
        val xMin: Float,
        val yMin: Float,
        val xMax: Float,
        val yMax: Float,
        val baselineY: Float,
        val fontSizePt: Float,
        val fontStyle: TextFontStyle,
        val isBold: Boolean,
        val isItalic: Boolean
    )

    private data class GraphicsState(
        var ctm: FloatArray = identityMatrix()
    )

    private val cacheLock = Any()
    private var cachedKey: CachedDocKey? = null
    private var cachedIndex: ParsedPdfIndex? = null

    suspend fun extractPageText(
        pdfFile: File,
        pageIndex: Int
    ): ExtractedPdfPageText = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() <= 0L || pdfFile.length() > MAX_DIRECT_PARSE_BYTES) {
            return@withContext ExtractedPdfPageText(
                pageIndex = pageIndex,
                hasSelectableText = false,
                blocks = emptyList(),
                rawCharacterCount = 0
            )
        }

        try {
            val bytes = pdfFile.readBytes()
            val index = getOrParseIndex(pdfFile, bytes)
            extractPageFromIndex(index, pageIndex)
        } catch (e: Exception) {
            Log.w(TAG, "Selectable text extraction fell back to image path for page ${pageIndex + 1}", e)
            ExtractedPdfPageText(
                pageIndex = pageIndex,
                hasSelectableText = false,
                blocks = emptyList(),
                rawCharacterCount = 0
            )
        }
    }

    /**
     * Direct in-memory entry point used for JVM unit verification as well as internal parsing.
     */
    internal fun extractPageTextFromBytes(
        pdfBytes: ByteArray,
        pageIndex: Int
    ): ExtractedPdfPageText {
        val index = parsePdfIndex(pdfBytes)
        return extractPageFromIndex(index, pageIndex)
    }

    private fun getOrParseIndex(pdfFile: File, bytes: ByteArray): ParsedPdfIndex {
        val key = CachedDocKey(pdfFile.absolutePath, pdfFile.lastModified(), pdfFile.length())
        synchronized(cacheLock) {
            val existing = cachedIndex
            if (cachedKey == key && existing != null) {
                return existing
            }
        }
        val parsed = parsePdfIndex(bytes)
        synchronized(cacheLock) {
            cachedKey = key
            cachedIndex = parsed
        }
        return parsed
    }

    private fun extractPageFromIndex(
        index: ParsedPdfIndex,
        pageIndex: Int
    ): ExtractedPdfPageText {
        val pageObjId = index.pageObjectIds.getOrNull(pageIndex)
            ?: return ExtractedPdfPageText(pageIndex, false, emptyList(), 0)
        val pageDict = index.objects[pageObjId].orEmpty()
        if (pageDict.isBlank()) {
            return ExtractedPdfPageText(pageIndex, false, emptyList(), 0)
        }

        val pageBox = parseBoxArray(pageDict, "/CropBox")
            ?: parseBoxArray(pageDict, "/MediaBox")
            ?: index.inheritedMediaBox[pageObjId]
            ?: floatArrayOf(0f, 0f, 595f, 842f)

        val pageWidthPt = max(1f, pageBox[2] - pageBox[0])
        val pageHeightPt = max(1f, pageBox[3] - pageBox[1])
        val rotateDeg = parseIntField(pageDict, "/Rotate") ?: 0

        val resourcesText = resolveResourcesDictionary(pageDict, index, pageObjId)
        val fontMap = parseFontsForPage(resourcesText, index)
        val contentStreams = resolvePageContentStreams(pageDict, index)
        if (contentStreams.isEmpty()) {
            return ExtractedPdfPageText(pageIndex, false, emptyList(), 0)
        }

        val combinedStream = buildString {
            contentStreams.forEach { chunk ->
                append(chunk)
                append('\n')
            }
        }

        val runs = parseContentStreamRuns(
            content = combinedStream,
            fontMap = fontMap,
            pageBox = pageBox,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            rotateDeg = rotateDeg
        )

        if (runs.isEmpty()) {
            return ExtractedPdfPageText(pageIndex, false, emptyList(), 0)
        }

        val blocks = groupRunsIntoBlocks(runs)
        val combinedText = blocks.joinToString(" ") { it.text }.trim()
        val readableStats = evaluateReadability(combinedText)

        // Require genuinely readable selectable text; otherwise let the scanned JPEG vision path handle it
        val hasSelectable = blocks.isNotEmpty() &&
            readableStats.alnumCount >= 24 &&
            readableStats.readableRatio >= 0.78f &&
            readableStats.suspiciousRatio <= 0.08f

        return ExtractedPdfPageText(
            pageIndex = pageIndex,
            hasSelectableText = hasSelectable,
            blocks = if (hasSelectable) blocks else emptyList(),
            rawCharacterCount = readableStats.alnumCount
        )
    }

    private data class ReadabilityStats(
        val alnumCount: Int,
        val readableRatio: Float,
        val suspiciousRatio: Float
    )

    private fun evaluateReadability(text: String): ReadabilityStats {
        if (text.isBlank()) return ReadabilityStats(0, 0f, 1f)
        var nonSpace = 0
        var alnum = 0
        var readable = 0
        var suspicious = 0
        for (ch in text) {
            if (ch.isWhitespace()) continue
            nonSpace++
            val code = ch.code
            when {
                ch.isLetterOrDigit() -> {
                    alnum++
                    readable++
                }
                ch in ".,;:!?()[]{}-–—/'\"@#%&*+=<>|•·°%$€£¥Rp" -> {
                    readable++
                }
                ch == '\uFFFD' || code < 0x20 || (code in 0xE000..0xF8FF) -> {
                    suspicious++
                }
                else -> {
                    readable++
                }
            }
        }
        if (nonSpace == 0) return ReadabilityStats(0, 0f, 1f)
        return ReadabilityStats(
            alnumCount = alnum,
            readableRatio = readable.toFloat() / nonSpace.toFloat(),
            suspiciousRatio = suspicious.toFloat() / nonSpace.toFloat()
        )
    }

    // =========================================================================
    // PDF OBJECT & STREAM INDEXING (PDF 1.4 + PDF 1.5+ /ObjStm)
    // =========================================================================

    private fun parsePdfIndex(pdfBytes: ByteArray): ParsedPdfIndex {
        val latin = String(pdfBytes, Charsets.ISO_8859_1)
        val objects = HashMap<Int, String>(128)
        val rawStreams = HashMap<Int, ByteArray>(64)

        // Scan indirect objects: "<num> <gen> obj ... endobj"
        val objHeaderRegex = Regex("""(?:^|[\r\n\s])(\d+)\s+(\d+)\s+obj(?:\s|<<|\[|\(|/)""")
        val matches = objHeaderRegex.findAll(latin).toList()

        for (i in matches.indices) {
            val match = matches[i]
            val objId = match.groupValues[1].toIntOrNull() ?: continue
            val contentStart = match.range.last // points at delimiter right after "obj"
            val nextObjStart = if (i + 1 < matches.size) matches[i + 1].range.first else latin.length
            val endObjIdx = latin.indexOf("endobj", contentStart).let { idx ->
                if (idx in contentStart until nextObjStart) idx else nextObjStart
            }
            if (endObjIdx <= contentStart) continue

            val rawBody = latin.substring(contentStart, endObjIdx)
            val streamMarkerIdx = findStreamKeyword(rawBody)
            if (streamMarkerIdx >= 0) {
                val dictPart = rawBody.substring(0, streamMarkerIdx).trim()
                objects[objId] = dictPart

                val absStreamKeyword = contentStart + streamMarkerIdx
                var dataStart = absStreamKeyword + "stream".length
                if (dataStart < pdfBytes.size && pdfBytes[dataStart] == '\r'.code.toByte()) dataStart++
                if (dataStart < pdfBytes.size && pdfBytes[dataStart] == '\n'.code.toByte()) dataStart++

                val endStreamRel = rawBody.lastIndexOf("endstream")
                if (endStreamRel > streamMarkerIdx) {
                    var dataEnd = contentStart + endStreamRel
                    while (dataEnd > dataStart && (pdfBytes[dataEnd - 1] == '\n'.code.toByte() || pdfBytes[dataEnd - 1] == '\r'.code.toByte())) {
                        dataEnd--
                    }
                    if (dataEnd > dataStart) {
                        val slice = pdfBytes.copyOfRange(dataStart, dataEnd)
                        val decoded = decodePdfStreamIfNeeded(dictPart, slice)
                        if (decoded != null) {
                            rawStreams[objId] = decoded
                        }
                    }
                }
            } else {
                objects[objId] = rawBody.trim()
            }
        }

        // Expand PDF 1.5+ /ObjStm compressed object streams
        val objStmIds = objects.entries
            .filter { (_, dict) -> Regex("""/Type\s*/ObjStm\b""").containsMatchIn(dict) }
            .map { it.key }

        for (stmId in objStmIds) {
            val dict = objects[stmId] ?: continue
            val streamBytes = rawStreams[stmId] ?: continue
            val firstOffset = parseIntField(dict, "/First") ?: continue
            val count = parseIntField(dict, "/N") ?: continue
            if (firstOffset <= 0 || firstOffset >= streamBytes.size || count <= 0) continue

            val headerStr = String(streamBytes, 0, firstOffset, Charsets.ISO_8859_1)
            val headerNums = Regex("""\d+""").findAll(headerStr).mapNotNull { it.value.toIntOrNull() }.toList()
            val entries = mutableListOf<Pair<Int, Int>>()
            var idx = 0
            while (idx + 1 < headerNums.size && entries.size < count) {
                entries += headerNums[idx] to headerNums[idx + 1]
                idx += 2
            }
            for (eIdx in entries.indices) {
                val (embeddedObjId, relOff) = entries[eIdx]
                val start = firstOffset + relOff
                val end = if (eIdx + 1 < entries.size) {
                    min(streamBytes.size, firstOffset + entries[eIdx + 1].second)
                } else {
                    streamBytes.size
                }
                if (start in 0 until end && !objects.containsKey(embeddedObjId)) {
                    objects[embeddedObjId] = String(streamBytes, start, end - start, Charsets.ISO_8859_1).trim()
                }
            }
        }

        val pageOrder = mutableListOf<Int>()
        val inheritedMediaBox = HashMap<Int, FloatArray>()
        val inheritedResources = HashMap<Int, String>()

        val rootId = findCatalogRootId(latin, objects)
        val rootPagesId = rootId?.let { objects[it] }?.let { parseRefField(it, "/Pages") }
        if (rootPagesId != null) {
            val visited = HashSet<Int>()
            collectPagesRecursive(
                nodeId = rootPagesId,
                objects = objects,
                visited = visited,
                parentMediaBox = null,
                parentResources = null,
                outPages = pageOrder,
                outMediaBox = inheritedMediaBox,
                outResources = inheritedResources
            )
        }

        // Fallback if /Root -> /Pages tree wasn't cleanly reachable
        if (pageOrder.isEmpty()) {
            objects.entries
                .filter { (_, dict) -> Regex("""/Type\s*/Page(?![a-zA-Z])""").containsMatchIn(dict) }
                .sortedBy { it.key }
                .forEach { (id, _) -> pageOrder += id }
        }

        return ParsedPdfIndex(
            objects = objects,
            rawStreams = rawStreams,
            pageObjectIds = pageOrder,
            inheritedMediaBox = inheritedMediaBox,
            inheritedResources = inheritedResources
        )
    }

    private fun findCatalogRootId(latin: String, objects: Map<Int, String>): Int? {
        val trailerMatch = Regex("""/Root\s+(\d+)\s+\d+\s+R""").findAll(latin).lastOrNull()
        val fromTrailer = trailerMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (fromTrailer != null && objects.containsKey(fromTrailer)) return fromTrailer
        return objects.entries.firstOrNull { (_, dict) ->
            Regex("""/Type\s*/Catalog\b""").containsMatchIn(dict)
        }?.key
    }

    private fun collectPagesRecursive(
        nodeId: Int,
        objects: Map<Int, String>,
        visited: MutableSet<Int>,
        parentMediaBox: FloatArray?,
        parentResources: String?,
        outPages: MutableList<Int>,
        outMediaBox: MutableMap<Int, FloatArray>,
        outResources: MutableMap<Int, String>
    ) {
        if (!visited.add(nodeId)) return
        val dict = objects[nodeId] ?: return
        val effectiveMediaBox = parseBoxArray(dict, "/MediaBox") ?: parentMediaBox
        val effectiveResources = extractResourcesInlineOrRef(dict, objects) ?: parentResources

        val isPagesNode = Regex("""/Type\s*/Pages\b""").containsMatchIn(dict) ||
            dict.contains("/Kids")
        val isLeafPage = Regex("""/Type\s*/Page(?![a-zA-Z])""").containsMatchIn(dict) && !dict.contains("/Kids")

        if (isLeafPage) {
            outPages += nodeId
            if (effectiveMediaBox != null) outMediaBox[nodeId] = effectiveMediaBox
            if (effectiveResources != null) outResources[nodeId] = effectiveResources
            return
        }

        if (isPagesNode) {
            val kidsRefs = parseRefArray(dict, "/Kids")
            for (kidId in kidsRefs) {
                collectPagesRecursive(
                    nodeId = kidId,
                    objects = objects,
                    visited = visited,
                    parentMediaBox = effectiveMediaBox,
                    parentResources = effectiveResources,
                    outPages = outPages,
                    outMediaBox = outMediaBox,
                    outResources = outResources
                )
            }
        }
    }

    private fun findStreamKeyword(body: String): Int {
        var idx = 0
        while (idx < body.length) {
            val found = body.indexOf("stream", idx)
            if (found < 0) return -1
            val prevOk = found == 0 || body[found - 1].isWhitespace() || body[found - 1] == '>'
            val afterIdx = found + 6
            val nextOk = afterIdx < body.length && (body[afterIdx] == '\n' || body[afterIdx] == '\r')
            if (prevOk && nextOk) return found
            idx = found + 6
        }
        return -1
    }

    private fun decodePdfStreamIfNeeded(dict: String, raw: ByteArray): ByteArray? {
        val hasFilter = dict.contains("/Filter")
        if (!hasFilter) return raw
        if (!dict.contains("/FlateDecode")) {
            // Skip image-specific filters (DCTDecode, JPXDecode, CCITTFaxDecode, etc.)
            return null
        }
        // Only handle pure FlateDecode (not chained with image filters)
        if (dict.contains("/DCTDecode") || dict.contains("/JPXDecode") || dict.contains("/JBIG2Decode")) {
            return null
        }
        return inflateFlate(raw)
    }

    private fun inflateFlate(compressed: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(min(compressed.size * 3, 64 * 1024))
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    if (out.size() + n > MAX_INFLATED_STREAM_BYTES) return null
                    out.write(buf, 0, n)
                } else {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                }
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    // =========================================================================
    // RESOURCES, FONTS & /ToUnicode CMAP PARSING
    // =========================================================================

    private fun resolveResourcesDictionary(
        pageDict: String,
        index: ParsedPdfIndex,
        pageObjId: Int
    ): String {
        return extractResourcesInlineOrRef(pageDict, index.objects)
            ?: index.inheritedResources[pageObjId]
            ?: ""
    }

    private fun extractResourcesInlineOrRef(
        dict: String,
        objects: Map<Int, String>
    ): String? {
        val refId = parseRefField(dict, "/Resources")
        if (refId != null) return objects[refId]
        val startIdx = dict.indexOf("/Resources")
        if (startIdx < 0) return null
        val subStart = dict.indexOf("<<", startIdx)
        if (subStart < 0) return null
        return extractBalancedDictionary(dict, subStart)
    }

    private fun parseFontsForPage(
        resourcesDict: String,
        index: ParsedPdfIndex
    ): Map<String, FontMetadata> {
        if (resourcesDict.isBlank()) return emptyMap()
        val fontDictText = run {
            val fontRef = parseRefField(resourcesDict, "/Font")
            if (fontRef != null) {
                index.objects[fontRef].orEmpty()
            } else {
                val fontIdx = resourcesDict.indexOf("/Font")
                if (fontIdx >= 0) {
                    val subStart = resourcesDict.indexOf("<<", fontIdx)
                    if (subStart >= 0) extractBalancedDictionary(resourcesDict, subStart).orEmpty() else ""
                } else {
                    ""
                }
            }
        }
        if (fontDictText.isBlank()) return emptyMap()

        val result = HashMap<String, FontMetadata>()
        val fontEntryRegex = Regex("""/([A-Za-z0-9_+.-]+)\s+(\d+)\s+\d+\s+R""")
        for (m in fontEntryRegex.findAll(fontDictText)) {
            val alias = m.groupValues[1]
            val fontObjId = m.groupValues[2].toIntOrNull() ?: continue
            val fontObj = index.objects[fontObjId] ?: continue

            val baseFont = Regex("""/BaseFont\s*/([^\s/<>\[\]()]+)""").find(fontObj)?.groupValues?.get(1).orEmpty()
            val lowerFont = baseFont.lowercase(Locale.ROOT)
            val style = when {
                lowerFont.contains("mono") || lowerFont.contains("courier") || lowerFont.contains("consolas") || lowerFont.contains("code") -> TextFontStyle.MONO
                lowerFont.contains("serif") && !lowerFont.contains("sans") ||
                    lowerFont.contains("times") || lowerFont.contains("georgia") ||
                    lowerFont.contains("garamond") || lowerFont.contains("cambria") ||
                    lowerFont.contains("palatino") || lowerFont.contains("minion") -> TextFontStyle.SERIF
                else -> TextFontStyle.SANS
            }
            val isBold = lowerFont.contains("bold") || lowerFont.contains("black") ||
                lowerFont.contains("heavy") || lowerFont.contains("semibold") || lowerFont.contains("demi")
            val isItalic = lowerFont.contains("italic") || lowerFont.contains("oblique") || lowerFont.contains("slant")

            val toUnicodeRef = parseRefField(fontObj, "/ToUnicode")
            val cmapData = toUnicodeRef?.let { index.rawStreams[it] }
            val (toUnicodeMap, codeLen) = if (cmapData != null) {
                parseToUnicodeCMap(String(cmapData, Charsets.ISO_8859_1))
            } else {
                val isType0 = Regex("""/Subtype\s*/Type0\b""").containsMatchIn(fontObj)
                emptyMap<Int, String>() to (if (isType0) 2 else 1)
            }

            result[alias] = FontMetadata(
                style = style,
                isBold = isBold,
                isItalic = isItalic,
                toUnicode = toUnicodeMap,
                codeByteLength = codeLen
            )
        }
        return result
    }

    private fun parseToUnicodeCMap(cmapText: String): Pair<Map<Int, String>, Int> {
        val map = HashMap<Int, String>(256)
        var detectedCodeBytes = 1

        // Parse beginbfchar ... endbfchar
        val bfCharBlockRegex = Regex("""beginbfchar(.*?)endbfchar""", RegexOption.DOT_MATCHES_ALL)
        val bfCharEntryRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
        for (block in bfCharBlockRegex.findAll(cmapText)) {
            for (entry in bfCharEntryRegex.findAll(block.groupValues[1])) {
                val srcHex = entry.groupValues[1]
                val dstHex = entry.groupValues[2]
                detectedCodeBytes = max(detectedCodeBytes, (srcHex.length + 1) / 2)
                val code = srcHex.toIntOrNull(16) ?: continue
                val unicode = decodeUtf16BeHex(dstHex)
                if (unicode.isNotEmpty()) {
                    map[code] = unicode
                }
            }
        }

        // Parse beginbfrange ... endbfrange
        val bfRangeBlockRegex = Regex("""beginbfrange(.*?)endbfrange""", RegexOption.DOT_MATCHES_ALL)
        val bfRangeSingleRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
        val bfRangeArrayRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*\[(.*?)]""", RegexOption.DOT_MATCHES_ALL)
        for (block in bfRangeBlockRegex.findAll(cmapText)) {
            val body = block.groupValues[1]
            for (entry in bfRangeSingleRegex.findAll(body)) {
                val startHex = entry.groupValues[1]
                val endHex = entry.groupValues[2]
                val dstHex = entry.groupValues[3]
                detectedCodeBytes = max(detectedCodeBytes, (startHex.length + 1) / 2)
                val startCode = startHex.toIntOrNull(16) ?: continue
                val endCode = endHex.toIntOrNull(16) ?: continue
                val dstStart = dstHex.toIntOrNull(16) ?: continue
                val span = min(endCode - startCode, 1024)
                for (offset in 0..span) {
                    val mapped = dstStart + offset
                    if (mapped in 1..0xFFFF) {
                        map[startCode + offset] = mapped.toChar().toString()
                    }
                }
            }
            for (entry in bfRangeArrayRegex.findAll(body)) {
                val startHex = entry.groupValues[1]
                val endHex = entry.groupValues[2]
                val arrBody = entry.groupValues[3]
                detectedCodeBytes = max(detectedCodeBytes, (startHex.length + 1) / 2)
                val startCode = startHex.toIntOrNull(16) ?: continue
                val endCode = endHex.toIntOrNull(16) ?: continue
                val items = Regex("""<([0-9A-Fa-f]+)>""").findAll(arrBody).map { it.groupValues[1] }.toList()
                for (i in items.indices) {
                    val code = startCode + i
                    if (code > endCode) break
                    val unicode = decodeUtf16BeHex(items[i])
                    if (unicode.isNotEmpty()) {
                        map[code] = unicode
                    }
                }
            }
        }

        return map to detectedCodeBytes.coerceIn(1, 2)
    }

    private fun decodeUtf16BeHex(hex: String): String {
        val clean = if (hex.length % 2 == 1) "0$hex" else hex
        if (clean.isEmpty()) return ""
        val bytes = ByteArray(clean.length / 2)
        for (i in bytes.indices) {
            bytes[i] = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
        return if (bytes.size >= 2 && bytes.size % 2 == 0) {
            String(bytes, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun resolvePageContentStreams(
        pageDict: String,
        index: ParsedPdfIndex
    ): List<String> {
        val singleRef = parseRefField(pageDict, "/Contents")
        val refIds = if (singleRef != null) {
            listOf(singleRef)
        } else {
            parseRefArray(pageDict, "/Contents")
        }
        if (refIds.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        for (id in refIds) {
            val bytes = index.rawStreams[id]
            if (bytes != null && bytes.isNotEmpty()) {
                result += String(bytes, Charsets.ISO_8859_1)
            } else {
                // Handle indirect array object for /Contents
                val objStr = index.objects[id]
                if (objStr != null && objStr.startsWith("[")) {
                    val nestedRefs = Regex("""(\d+)\s+\d+\s+R""").findAll(objStr)
                        .mapNotNull { it.groupValues[1].toIntOrNull() }
                        .toList()
                    for (nestedId in nestedRefs) {
                        val nestedBytes = index.rawStreams[nestedId] ?: continue
                        if (nestedBytes.isNotEmpty()) {
                            result += String(nestedBytes, Charsets.ISO_8859_1)
                        }
                    }
                }
            }
        }
        return result
    }

    // =========================================================================
    // PDF CONTENT STREAM TOKENIZER & TEXT STATE MACHINE
    // =========================================================================

    private sealed interface PdfToken {
        data class Number(val value: Float) : PdfToken
        data class Name(val name: String) : PdfToken
        data class LiteralString(val bytes: ByteArray) : PdfToken
        data class HexString(val bytes: ByteArray) : PdfToken
        data class ArrayToken(val items: List<PdfToken>) : PdfToken
        data class Operator(val op: String) : PdfToken
    }

    private fun parseContentStreamRuns(
        content: String,
        fontMap: Map<String, FontMetadata>,
        pageBox: FloatArray,
        pageWidthPt: Float,
        pageHeightPt: Float,
        rotateDeg: Int
    ): List<RawTextRun> {
        val tokens = tokenizeContentStream(content)
        if (tokens.isEmpty()) return emptyList()

        val runs = mutableListOf<RawTextRun>()
        val gsStack = ArrayDeque<GraphicsState>()
        var currentGs = GraphicsState()

        var inText = false
        var textMatrix = identityMatrix()
        var textLineMatrix = identityMatrix()
        var textLeading = 0f
        var horizScale = 1f
        var currentFontSize = 11f
        var currentFontMeta: FontMetadata? = null

        val operands = mutableListOf<PdfToken>()

        fun emitTextBytes(bytes: ByteArray) {
            val decoded = decodeTextBytes(bytes, currentFontMeta)
            if (decoded.isEmpty()) return

            // Compute effective matrix = textMatrix * ctm
            val combined = multiplyMatrices(textMatrix, currentGs.ctm)
            val fontScaleY = max(4f, kotlin.math.hypot(combined[2].toDouble(), combined[3].toDouble()).toFloat() * abs(currentFontSize))
            val fontScaleX = max(4f, kotlin.math.hypot(combined[0].toDouble(), combined[1].toDouble()).toFloat() * abs(currentFontSize) * horizScale)

            val pdfX = combined[4]
            val pdfY = combined[5]
            val estimatedWidthPt = estimateRunWidthPt(decoded, fontScaleX)

            if (decoded.isNotBlank()) {
                val normTopLeft = pdfPointToNormalized(
                    xPt = pdfX,
                    yPt = pdfY + fontScaleY * 0.88f,
                    pageBox = pageBox,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt,
                    rotateDeg = rotateDeg
                )
                val normBottomRight = pdfPointToNormalized(
                    xPt = pdfX + estimatedWidthPt,
                    yPt = pdfY - fontScaleY * 0.24f,
                    pageBox = pageBox,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt,
                    rotateDeg = rotateDeg
                )
                val xMin = min(normTopLeft.first, normBottomRight.first).coerceIn(0f, 996f)
                val xMax = max(normTopLeft.first, normBottomRight.first).coerceIn(xMin + 2f, 1000f)
                val yMin = min(normTopLeft.second, normBottomRight.second).coerceIn(0f, 996f)
                val yMax = max(normTopLeft.second, normBottomRight.second).coerceIn(yMin + 2f, 1000f)
                val baselineNorm = pdfPointToNormalized(
                    xPt = pdfX,
                    yPt = pdfY,
                    pageBox = pageBox,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt,
                    rotateDeg = rotateDeg
                ).second

                runs += RawTextRun(
                    text = decoded,
                    xMin = xMin,
                    yMin = yMin,
                    xMax = xMax,
                    yMax = yMax,
                    baselineY = baselineNorm,
                    fontSizePt = fontScaleY,
                    fontStyle = currentFontMeta?.style ?: TextFontStyle.SANS,
                    isBold = currentFontMeta?.isBold ?: false,
                    isItalic = currentFontMeta?.isItalic ?: false
                )
            }

            // Advance textMatrix horizontally along text space
            val advanceTextSpace = estimateRunWidthPt(decoded, abs(currentFontSize) * horizScale)
            textMatrix = multiplyMatrices(
                floatArrayOf(1f, 0f, 0f, 1f, advanceTextSpace, 0f),
                textMatrix
            )
        }

        for (tok in tokens) {
            if (tok !is PdfToken.Operator) {
                operands += tok
                continue
            }

            when (tok.op) {
                "q" -> {
                    gsStack.addLast(GraphicsState(currentGs.ctm.copyOf()))
                }
                "Q" -> {
                    if (gsStack.isNotEmpty()) {
                        currentGs = gsStack.removeLast()
                    }
                }
                "cm" -> {
                    if (operands.size >= 6) {
                        val m = floatArrayOf(
                            operands.numAt(operands.size - 6),
                            operands.numAt(operands.size - 5),
                            operands.numAt(operands.size - 4),
                            operands.numAt(operands.size - 3),
                            operands.numAt(operands.size - 2),
                            operands.numAt(operands.size - 1)
                        )
                        currentGs.ctm = multiplyMatrices(m, currentGs.ctm)
                    }
                }
                "BT" -> {
                    inText = true
                    textMatrix = identityMatrix()
                    textLineMatrix = identityMatrix()
                }
                "ET" -> {
                    inText = false
                }
                "Tf" -> {
                    if (operands.size >= 2) {
                        val fontName = (operands[operands.size - 2] as? PdfToken.Name)?.name
                        val size = operands.numAt(operands.size - 1)
                        if (size != 0f) currentFontSize = size
                        currentFontMeta = fontName?.let { fontMap[it] }
                    }
                }
                "TL" -> {
                    if (operands.isNotEmpty()) {
                        textLeading = operands.numAt(operands.size - 1)
                    }
                }
                "Tz" -> {
                    if (operands.isNotEmpty()) {
                        val scalePct = operands.numAt(operands.size - 1)
                        if (scalePct > 0f) horizScale = scalePct / 100f
                    }
                }
                "Tm" -> {
                    if (operands.size >= 6) {
                        val m = floatArrayOf(
                            operands.numAt(operands.size - 6),
                            operands.numAt(operands.size - 5),
                            operands.numAt(operands.size - 4),
                            operands.numAt(operands.size - 3),
                            operands.numAt(operands.size - 2),
                            operands.numAt(operands.size - 1)
                        )
                        textMatrix = m
                        textLineMatrix = m.copyOf()
                    }
                }
                "Td" -> {
                    if (operands.size >= 2) {
                        val tx = operands.numAt(operands.size - 2)
                        val ty = operands.numAt(operands.size - 1)
                        textLineMatrix = multiplyMatrices(
                            floatArrayOf(1f, 0f, 0f, 1f, tx, ty),
                            textLineMatrix
                        )
                        textMatrix = textLineMatrix.copyOf()
                    }
                }
                "TD" -> {
                    if (operands.size >= 2) {
                        val tx = operands.numAt(operands.size - 2)
                        val ty = operands.numAt(operands.size - 1)
                        textLeading = -ty
                        textLineMatrix = multiplyMatrices(
                            floatArrayOf(1f, 0f, 0f, 1f, tx, ty),
                            textLineMatrix
                        )
                        textMatrix = textLineMatrix.copyOf()
                    }
                }
                "T*" -> {
                    textLineMatrix = multiplyMatrices(
                        floatArrayOf(1f, 0f, 0f, 1f, 0f, -textLeading),
                        textLineMatrix
                    )
                    textMatrix = textLineMatrix.copyOf()
                }
                "Tj" -> {
                    if (inText && operands.isNotEmpty()) {
                        val last = operands.last()
                        when (last) {
                            is PdfToken.LiteralString -> emitTextBytes(last.bytes)
                            is PdfToken.HexString -> emitTextBytes(last.bytes)
                            else -> Unit
                        }
                    }
                }
                "'" -> {
                    if (inText && operands.isNotEmpty()) {
                        textLineMatrix = multiplyMatrices(
                            floatArrayOf(1f, 0f, 0f, 1f, 0f, -textLeading),
                            textLineMatrix
                        )
                        textMatrix = textLineMatrix.copyOf()
                        val last = operands.last()
                        when (last) {
                            is PdfToken.LiteralString -> emitTextBytes(last.bytes)
                            is PdfToken.HexString -> emitTextBytes(last.bytes)
                            else -> Unit
                        }
                    }
                }
                "\"" -> {
                    if (inText && operands.size >= 3) {
                        textLineMatrix = multiplyMatrices(
                            floatArrayOf(1f, 0f, 0f, 1f, 0f, -textLeading),
                            textLineMatrix
                        )
                        textMatrix = textLineMatrix.copyOf()
                        val last = operands.last()
                        when (last) {
                            is PdfToken.LiteralString -> emitTextBytes(last.bytes)
                            is PdfToken.HexString -> emitTextBytes(last.bytes)
                            else -> Unit
                        }
                    }
                }
                "TJ" -> {
                    if (inText && operands.isNotEmpty()) {
                        val arr = operands.last() as? PdfToken.ArrayToken
                        if (arr != null) {
                            val combined = StringBuilder()
                            val startMatrix = textMatrix.copyOf()
                            var totalAdvanceTextSpace = 0f
                            for (item in arr.items) {
                                when (item) {
                                    is PdfToken.LiteralString -> {
                                        val s = decodeTextBytes(item.bytes, currentFontMeta)
                                        combined.append(s)
                                        totalAdvanceTextSpace += estimateRunWidthPt(s, abs(currentFontSize) * horizScale)
                                    }
                                    is PdfToken.HexString -> {
                                        val s = decodeTextBytes(item.bytes, currentFontMeta)
                                        combined.append(s)
                                        totalAdvanceTextSpace += estimateRunWidthPt(s, abs(currentFontSize) * horizScale)
                                    }
                                    is PdfToken.Number -> {
                                        // Negative kerning pushes text forward; > 160 thousandths em usually represents a word space
                                        val shift = (-item.value / 1000f) * abs(currentFontSize) * horizScale
                                        totalAdvanceTextSpace += shift
                                        if (item.value <= -160f && combined.isNotEmpty() && !combined.last().isWhitespace()) {
                                            combined.append(' ')
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                            val finalStr = combined.toString()
                            if (finalStr.isNotBlank()) {
                                val mat = multiplyMatrices(startMatrix, currentGs.ctm)
                                val fontScaleY = max(4f, kotlin.math.hypot(mat[2].toDouble(), mat[3].toDouble()).toFloat() * abs(currentFontSize))
                                val scaleXFactor = max(0.25f, kotlin.math.hypot(mat[0].toDouble(), mat[1].toDouble()).toFloat())
                                val pdfX = mat[4]
                                val pdfY = mat[5]
                                val widthPt = max(
                                    estimateRunWidthPt(finalStr, fontScaleY * horizScale),
                                    totalAdvanceTextSpace * scaleXFactor
                                )
                                val normTL = pdfPointToNormalized(pdfX, pdfY + fontScaleY * 0.88f, pageBox, pageWidthPt, pageHeightPt, rotateDeg)
                                val normBR = pdfPointToNormalized(pdfX + widthPt, pdfY - fontScaleY * 0.24f, pageBox, pageWidthPt, pageHeightPt, rotateDeg)
                                val xMin = min(normTL.first, normBR.first).coerceIn(0f, 996f)
                                val xMax = max(normTL.first, normBR.first).coerceIn(xMin + 2f, 1000f)
                                val yMin = min(normTL.second, normBR.second).coerceIn(0f, 996f)
                                val yMax = max(normTL.second, normBR.second).coerceIn(yMin + 2f, 1000f)
                                val baselineNorm = pdfPointToNormalized(pdfX, pdfY, pageBox, pageWidthPt, pageHeightPt, rotateDeg).second

                                runs += RawTextRun(
                                    text = finalStr,
                                    xMin = xMin,
                                    yMin = yMin,
                                    xMax = xMax,
                                    yMax = yMax,
                                    baselineY = baselineNorm,
                                    fontSizePt = fontScaleY,
                                    fontStyle = currentFontMeta?.style ?: TextFontStyle.SANS,
                                    isBold = currentFontMeta?.isBold ?: false,
                                    isItalic = currentFontMeta?.isItalic ?: false
                                )
                            }
                            textMatrix = multiplyMatrices(
                                floatArrayOf(1f, 0f, 0f, 1f, totalAdvanceTextSpace, 0f),
                                startMatrix
                            )
                        }
                    }
                }
            }

            operands.clear()
        }

        return runs
    }

    private fun tokenizeContentStream(src: String): List<PdfToken> {
        val out = mutableListOf<PdfToken>()
        val n = src.length
        var i = 0

        fun skipWsAndComments() {
            while (i < n) {
                val ch = src[i]
                if (ch == '%') {
                    while (i < n && src[i] != '\n' && src[i] != '\r') i++
                } else if (ch <= ' ') {
                    i++
                } else {
                    break
                }
            }
        }

        fun readLiteralString(): PdfToken.LiteralString {
            i++ // skip '('
            val buf = ByteArrayOutputStream()
            var depth = 1
            while (i < n && depth > 0) {
                val ch = src[i++]
                when (ch) {
                    '\\' -> {
                        if (i >= n) break
                        val esc = src[i++]
                        when (esc) {
                            'n' -> buf.write('\n'.code)
                            'r' -> buf.write('\r'.code)
                            't' -> buf.write('\t'.code)
                            'b' -> buf.write('\b'.code)
                            'f' -> buf.write(0x0C)
                            '(', ')', '\\' -> buf.write(esc.code)
                            '\r' -> {
                                if (i < n && src[i] == '\n') i++
                            }
                            '\n' -> Unit
                            in '0'..'7' -> {
                                var oct = esc - '0'
                                var digits = 1
                                while (digits < 3 && i < n && src[i] in '0'..'7') {
                                    oct = oct * 8 + (src[i++] - '0')
                                    digits++
                                }
                                buf.write(oct and 0xFF)
                            }
                            else -> buf.write(esc.code and 0xFF)
                        }
                    }
                    '(' -> {
                        depth++
                        buf.write('('.code)
                    }
                    ')' -> {
                        depth--
                        if (depth > 0) buf.write(')'.code)
                    }
                    else -> buf.write(ch.code and 0xFF)
                }
            }
            return PdfToken.LiteralString(buf.toByteArray())
        }

        fun readHexString(): PdfToken.HexString {
            i++ // skip '<'
            val hex = StringBuilder()
            while (i < n && src[i] != '>') {
                val ch = src[i++]
                if (ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F') {
                    hex.append(ch)
                }
            }
            if (i < n && src[i] == '>') i++
            if (hex.length % 2 == 1) hex.append('0')
            val bytes = ByteArray(hex.length / 2)
            for (b in bytes.indices) {
                bytes[b] = hex.substring(b * 2, b * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
            }
            return PdfToken.HexString(bytes)
        }

        fun readNextToken(): PdfToken? {
            skipWsAndComments()
            if (i >= n) return null
            val ch = src[i]
            return when {
                ch == '(' -> readLiteralString()
                ch == '<' && i + 1 < n && src[i + 1] == '<' -> {
                    // Skip inline dictionary << ... >>
                    i += 2
                    var depth = 1
                    while (i < n && depth > 0) {
                        if (src[i] == '<' && i + 1 < n && src[i + 1] == '<') {
                            depth++
                            i += 2
                        } else if (src[i] == '>' && i + 1 < n && src[i + 1] == '>') {
                            depth--
                            i += 2
                        } else {
                            i++
                        }
                    }
                    readNextToken()
                }
                ch == '<' -> readHexString()
                ch == '[' -> {
                    i++
                    val items = mutableListOf<PdfToken>()
                    while (i < n) {
                        skipWsAndComments()
                        if (i >= n || src[i] == ']') {
                            if (i < n) i++
                            break
                        }
                        val item = readNextToken() ?: break
                        items += item
                    }
                    PdfToken.ArrayToken(items)
                }
                ch == '/' -> {
                    i++
                    val start = i
                    while (i < n && !isPdfDelimiter(src[i]) && src[i] > ' ') i++
                    PdfToken.Name(src.substring(start, i))
                }
                ch == ']' || ch == '>' || ch == ')' -> {
                    i++
                    readNextToken()
                }
                else -> {
                    val start = i
                    while (i < n && !isPdfDelimiter(src[i]) && src[i] > ' ') i++
                    val word = src.substring(start, i)
                    val num = word.toFloatOrNull()
                    if (num != null) PdfToken.Number(num) else PdfToken.Operator(word)
                }
            }
        }

        while (i < n) {
            val tok = readNextToken() ?: break
            out += tok
        }
        return out
    }

    private fun isPdfDelimiter(ch: Char): Boolean {
        return ch == '(' || ch == ')' || ch == '<' || ch == '>' ||
            ch == '[' || ch == ']' || ch == '{' || ch == '}' || ch == '/' || ch == '%'
    }

    private fun decodeTextBytes(bytes: ByteArray, font: FontMetadata?): String {
        if (bytes.isEmpty()) return ""
        val map = font?.toUnicode.orEmpty()
        if (map.isNotEmpty()) {
            val sb = StringBuilder(bytes.size)
            val step = if (font?.codeByteLength == 2 && bytes.size >= 2 && bytes.size % 2 == 0) 2 else 1
            var i = 0
            while (i < bytes.size) {
                if (step == 2 && i + 1 < bytes.size) {
                    val code2 = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
                    val mapped = map[code2]
                    if (mapped != null) {
                        sb.append(mapped)
                        i += 2
                        continue
                    }
                }
                val code1 = bytes[i].toInt() and 0xFF
                val mapped1 = map[code1]
                if (mapped1 != null) {
                    sb.append(mapped1)
                } else if (code1 in 0x20..0x7E) {
                    sb.append(code1.toChar())
                }
                i++
            }
            return sb.toString()
        }

        // UTF-16BE BOM check
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        // WinAnsi / ISO-8859-1 fallback
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val code = b.toInt() and 0xFF
            val ch = when (code) {
                0x80 -> '€'
                0x85 -> '…'
                0x91 -> '‘'
                0x92 -> '’'
                0x93 -> '“'
                0x94 -> '”'
                0x95 -> '•'
                0x96 -> '–'
                0x97 -> '—'
                0x99 -> '™'
                0xA0 -> ' '
                else -> code.toChar()
            }
            if (ch >= ' ' || ch == '\t') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    // =========================================================================
    // RUN -> LINE -> PARAGRAPH/CELL BLOCK GROUPING
    // =========================================================================

    private fun groupRunsIntoBlocks(runs: List<RawTextRun>): List<ExtractedPdfTextBlock> {
        if (runs.isEmpty()) return emptyList()

        // 1. Sort top-to-bottom, left-to-right and merge runs on the same baseline into lines
        val sorted = runs.sortedWith(compareBy<RawTextRun> { it.baselineY }.thenBy { it.xMin })
        val lines = mutableListOf<MutableList<RawTextRun>>()

        for (run in sorted) {
            val runH = max(4f, run.yMax - run.yMin)
            val matchedLine = lines.lastOrNull()?.takeIf { line ->
                val ref = line.first()
                val refH = max(4f, ref.yMax - ref.yMin)
                val baselineTol = max(refH, runH) * 0.48f
                abs(run.baselineY - ref.baselineY) <= baselineTol
            }
            if (matchedLine != null) {
                matchedLine += run
            } else {
                lines += mutableListOf(run)
            }
        }

        // 2. Split lines horizontally if there is a wide column gap (preserves table columns!)
        data class TextLine(
            val text: String,
            val xMin: Float,
            val yMin: Float,
            val xMax: Float,
            val yMax: Float,
            val fontSizePt: Float,
            val fontStyle: TextFontStyle,
            val isBold: Boolean,
            val isItalic: Boolean
        )

        val splitLines = mutableListOf<TextLine>()
        for (rawLine in lines) {
            val ordered = rawLine.sortedBy { it.xMin }
            val segments = mutableListOf<MutableList<RawTextRun>>()
            for (run in ordered) {
                val currentSeg = segments.lastOrNull()
                if (currentSeg == null) {
                    segments += mutableListOf(run)
                } else {
                    val prev = currentSeg.last()
                    val gapX = run.xMin - prev.xMax
                    val colGapThreshold = max(36f, prev.fontSizePt * 2.8f)
                    if (gapX > colGapThreshold) {
                        segments += mutableListOf(run)
                    } else {
                        currentSeg += run
                    }
                }
            }

            for (seg in segments) {
                val sb = StringBuilder()
                for (i in seg.indices) {
                    val cur = seg[i]
                    if (i > 0) {
                        val prev = seg[i - 1]
                        val gap = cur.xMin - prev.xMax
                        val needSpace = gap > max(2.2f, prev.fontSizePt * 0.16f) &&
                            sb.isNotEmpty() && !sb.last().isWhitespace() &&
                            !cur.text.first().isWhitespace()
                        if (needSpace) sb.append(' ')
                    }
                    sb.append(cur.text)
                }
                val cleanText = sb.toString().replace(Regex("\\s+"), " ").trim()
                if (cleanText.isEmpty()) continue
                val dominant = seg.maxByOrNull { it.text.length } ?: seg.first()
                splitLines += TextLine(
                    text = cleanText,
                    xMin = seg.minOf { it.xMin },
                    yMin = seg.minOf { it.yMin },
                    xMax = seg.maxOf { it.xMax },
                    yMax = seg.maxOf { it.yMax },
                    fontSizePt = dominant.fontSizePt,
                    fontStyle = dominant.fontStyle,
                    isBold = dominant.isBold,
                    isItalic = dominant.isItalic
                )
            }
        }

        // 3. Merge consecutive lines in the same column/paragraph into clean blocks
        val grouped = mutableListOf<MutableList<TextLine>>()
        for (line in splitLines.sortedWith(compareBy<TextLine> { it.yMin }.thenBy { it.xMin })) {
            val lineH = max(6f, line.yMax - line.yMin)
            val targetGroup = grouped.lastOrNull { grp ->
                val prev = grp.last()
                val prevH = max(6f, prev.yMax - prev.yMin)
                val vGap = line.yMin - prev.yMax
                val sameFontSize = abs(line.fontSizePt - prev.fontSizePt) <= max(1.5f, prev.fontSizePt * 0.14f)
                val sameWeight = line.isBold == prev.isBold && line.fontStyle == prev.fontStyle
                val closeVertically = vGap in (-prevH * 0.3f)..(max(prevH, lineH) * 0.85f)
                val alignedLeft = abs(line.xMin - grp.first().xMin) <= 32f
                val horizOverlap = min(line.xMax, prev.xMax) - max(line.xMin, prev.xMin) > 20f
                val prevLooksLikeParagraphLine = prev.text.length >= 28 && !prev.isBold
                sameFontSize && sameWeight && closeVertically && alignedLeft && horizOverlap && prevLooksLikeParagraphLine
            }

            if (targetGroup != null) {
                targetGroup += line
            } else {
                grouped += mutableListOf(line)
            }
        }

        return grouped.map { grp ->
            val xMin = grp.minOf { it.xMin }.coerceIn(0f, 995f)
            val yMin = grp.minOf { it.yMin }.coerceIn(0f, 995f)
            val xMax = grp.maxOf { it.xMax }.coerceIn(xMin + 4f, 1000f)
            val yMax = grp.maxOf { it.yMax }.coerceIn(yMin + 4f, 1000f)
            val centerX = (xMin + xMax) / 2f
            val align = when {
                grp.size <= 2 && xMin > 130f && xMax < 870f && abs(centerX - 500f) < 55f -> TextAlignStyle.CENTER
                grp.size <= 2 && xMin > 580f && xMax > 850f -> TextAlignStyle.RIGHT
                else -> TextAlignStyle.LEFT
            }
            val first = grp.first()
            val joinedText = grp.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
            ExtractedPdfTextBlock(
                text = joinedText,
                yMin = yMin,
                xMin = xMin,
                yMax = yMax,
                xMax = xMax,
                fontStyle = first.fontStyle,
                isBold = first.isBold,
                isItalic = first.isItalic,
                alignment = align
            )
        }
    }

    // =========================================================================
    // GEOMETRY & PARSING UTILITIES
    // =========================================================================

    private fun estimateRunWidthPt(text: String, effectiveFontSizePt: Float): Float {
        var units = 0f
        for (ch in text) {
            units += when {
                ch == ' ' -> 0.28f
                ch in "ilI1.,;:'!|[]" -> 0.28f
                ch in "mwMW@%" -> 0.78f
                ch.isUpperCase() -> 0.62f
                ch.code > 0x2E80 -> 0.95f // CJK full-width
                else -> 0.50f
            }
        }
        return max(effectiveFontSizePt * 0.4f, units * effectiveFontSizePt)
    }

    private fun pdfPointToNormalized(
        xPt: Float,
        yPt: Float,
        pageBox: FloatArray,
        pageWidthPt: Float,
        pageHeightPt: Float,
        rotateDeg: Int
    ): Pair<Float, Float> {
        val nx = ((xPt - pageBox[0]) / pageWidthPt).coerceIn(0f, 1f)
        val nyTopDown = (1f - ((yPt - pageBox[1]) / pageHeightPt)).coerceIn(0f, 1f)
        val rot = ((rotateDeg % 360) + 360) % 360
        return when (rot) {
            90 -> (1f - nyTopDown) * 1000f to nx * 1000f
            180 -> (1f - nx) * 1000f to (1f - nyTopDown) * 1000f
            270 -> nyTopDown * 1000f to (1f - nx) * 1000f
            else -> nx * 1000f to nyTopDown * 1000f
        }
    }

    private fun identityMatrix(): FloatArray = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)

    private fun multiplyMatrices(a: FloatArray, b: FloatArray): FloatArray {
        return floatArrayOf(
            a[0] * b[0] + a[1] * b[2],
            a[0] * b[1] + a[1] * b[3],
            a[2] * b[0] + a[3] * b[2],
            a[2] * b[1] + a[3] * b[3],
            a[4] * b[0] + a[5] * b[2] + b[4],
            a[4] * b[1] + a[5] * b[3] + b[5]
        )
    }

    private fun List<PdfToken>.numAt(idx: Int): Float {
        return (getOrNull(idx) as? PdfToken.Number)?.value ?: 0f
    }

    private fun parseBoxArray(dict: String, key: String): FloatArray? {
        val regex = Regex("""${Regex.escape(key)}\s*\[\s*(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s*]""")
        val m = regex.find(dict) ?: return null
        val x0 = m.groupValues[1].toFloatOrNull() ?: return null
        val y0 = m.groupValues[2].toFloatOrNull() ?: return null
        val x1 = m.groupValues[3].toFloatOrNull() ?: return null
        val y1 = m.groupValues[4].toFloatOrNull() ?: return null
        return floatArrayOf(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
    }

    private fun parseIntField(dict: String, key: String): Int? {
        val regex = Regex("""${Regex.escape(key)}\s+(-?\d+)""")
        return regex.find(dict)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun parseRefField(dict: String, key: String): Int? {
        val regex = Regex("""${Regex.escape(key)}\s+(\d+)\s+\d+\s+R""")
        return regex.find(dict)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun parseRefArray(dict: String, key: String): List<Int> {
        val regex = Regex("""${Regex.escape(key)}\s*\[(.*?)]""", RegexOption.DOT_MATCHES_ALL)
        val body = regex.find(dict)?.groupValues?.getOrNull(1) ?: return emptyList()
        return Regex("""(\d+)\s+\d+\s+R""").findAll(body)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList()
    }

    private fun extractBalancedDictionary(src: String, startIdx: Int): String? {
        if (startIdx < 0 || startIdx + 1 >= src.length) return null
        var depth = 0
        var i = startIdx
        while (i < src.length) {
            if (src[i] == '<' && i + 1 < src.length && src[i + 1] == '<') {
                depth++
                i += 2
            } else if (src[i] == '>' && i + 1 < src.length && src[i + 1] == '>') {
                depth--
                i += 2
                if (depth == 0) {
                    return src.substring(startIdx, i)
                }
            } else {
                i++
            }
        }
        return null
    }
}
