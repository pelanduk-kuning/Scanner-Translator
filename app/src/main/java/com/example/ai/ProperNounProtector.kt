package com.example.ai

import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale

data class PlaceholderEntry(
    val index: Int,
    val token: String,
    val originalText: String
)

data class ProtectedTextPlan(
    val prefix: String,
    val maskedText: String,
    val placeholders: List<PlaceholderEntry>,
    val detectedTerms: List<String>,
    val skipTranslation: Boolean
)

/**
 * On-device Proper Noun & Entity Protector for Google ML Kit Neural Machine Translation.
 *
 * Detects people names, company/organization names, brands, cities/places, technical standards,
 * emails, URLs, and user glossary terms BEFORE calling Google MT, replaces them with NMT-safe
 * opaque placeholders (e.g. ZQX00), and restores exact original casing afterward.
 */
object ProperNounProtector {

    private data class SpanMatch(
        val start: Int,
        val end: Int,
        val text: String
    )

    private val PLACEHOLDER_PREFIX_CANDIDATES = listOf("ZQX", "QXZ", "VQX", "XQV", "KZQ")

    // 1. Emails, URLs, domains, handles
    private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val URL_REGEX = Regex("""\b(?:https?://|www\.)[^\s<>()]+""", RegexOption.IGNORE_CASE)
    private val DOMAIN_REGEX = Regex(
        """\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.(?:com|org|net|id|co\.id|go\.id|ac\.id|or\.id|edu|gov|io|ai|dev|app)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HANDLE_REGEX = Regex("""(?<=^|\s)@[A-Za-z0-9_.-]{2,}""")

    // 2. Technical codes, model numbers, hyphenated/slashed standards (ISO-9001, COVID-19, HTTP/2, UTF-8, SKU-4021)
    private val TECH_CODE_REGEX = Regex("""\b[A-Z]{2,}[A-Z0-9]*(?:[-/][A-Z0-9]+)+\b""")

    // 3. CamelCase / Mixed-case brands & software names (iPhone, WhatsApp, GitHub, YouTube, JavaScript, macOS, OpenAI)
    private val MIXED_CASE_BRAND_REGEX = Regex("""\b(?:[a-z]{1,4}[A-Z][A-Za-z0-9]*|[A-Z][a-z]+[A-Z][A-Za-z0-9]*)\b""")

    // 4. Organization & place prefixes (Indonesian + International)
    // Captures prefix + 1..5 capitalized words (allowing short connectors like "of", "and", "&", "de")
    private val ORG_PREFIX_REGEX = Regex(
        """\b(?:PT\.?|CV\.?|UD\.?|FA\.?|PD\.?|Perum|Yayasan|Koperasi|Universitas|Institut|Politeknik|Bank|RSUD|RS|Jl\.?|Jalan|Gunung|Danau|Pulau|Sungai|Bandara|Stasiun|Pelabuhan|Mount|Mt\.?|Lake|Saint|St\.?|Fort|Port)\s+[A-ZÀ-Ý][A-Za-zÀ-ÿ0-9&'.-]*(?:(?:\s+(?:of|the|and|&|de|la|di|dan|al))?\s+[A-ZÀ-Ý][A-Za-zÀ-ÿ0-9&'.-]*){0,4}(?:\s+(?:Tbk\.?|Persero|Inc\.?|Ltd\.?|LLC|Corp\.?))?(?!\w)"""
    )

    // 5. Organization / Company / Institution suffixes (Apple Inc., Google LLC, Microsoft Corporation, Stanford University)
    private val ORG_SUFFIX_REGEX = Regex(
        """\b[A-ZÀ-Ý][A-Za-zÀ-ÿ0-9&'.-]*(?:\s+(?:of|the|and|&|de|la|[A-ZÀ-Ý][A-Za-zÀ-ÿ0-9&'.-]*)){0,4}\s+(?:Inc\.?|Corp\.?|Corporation|Ltd\.?|Limited|LLC|LLP|PLC|GmbH|AG|S\.A\.|B\.V\.|Pte\.?\s*Ltd\.?|Sdn\.?\s*Bhd\.?|Tbk\.?|Persero|Group|Holdings|Technologies|Systems|Labs|Studios|Solutions|Ventures|Partners|Foundation|Association|Institute|University|College|Airlines|Airways|Motors|Electronics|Communications)(?!\w)"""
    )

    // 6. Person names following titles/honorifics (only protects the name, leaving translatable role titles like "President" / "Bapak" free to translate, while keeping "Dr." / "Mr." natural)
    private val HONORIFIC_NAME_REGEX = Regex(
        """\b(?:Mr\.?|Mrs\.?|Ms\.?|Miss|Dr\.?|Prof\.?|Ir\.?|Drs\.?|Dra\.?|H\.|Hj\.|KH\.?|K\.H\.|Ust\.?|Bp\.?|Bpk\.?|Bapak|Ibu|Sdr\.?|Sdri\.?|Sir|Lord|Lady|President|Presiden|Governor|Gubernur|Mayor|Walikota|Bupati|Minister|Menteri|Director|Direktur|CEO|CTO|CFO)\s+([A-ZÀ-Ý][a-zà-ÿ'-]+(?:\s+(?:[A-ZÀ-Ý][a-zà-ÿ'-]+|[A-ZÀ-Ý]\.(?!\w)|bin|binti|al-|van|von|de|da|del)){0,3})"""
    )

    // 7. Standalone ALL-CAPS acronyms (2..6 letters) in mixed-case text
    private val ACRONYM_REGEX = Regex("""\b[A-Z]{2,6}\b""")

    // Capitalized word token (supporting accented Latin letters)
    private val WORD_TOKEN_REGEX = Regex("""[A-Za-zÀ-ÿ][A-Za-zÀ-ÿ'-]*""")

    private val KNOWN_ENTITIES: Set<String> = setOf(
        // Global tech & brands that often collide with common words or get mangled
        "google", "apple", "amazon", "microsoft", "meta", "alphabet", "oracle", "tesla", "nvidia",
        "intel", "amd", "qualcomm", "samsung", "sony", "nintendo", "huawei", "xiaomi", "oppo", "vivo",
        "lenovo", "asus", "acer", "dell", "cisco", "ibm", "sap", "salesforce", "shopify", "stripe",
        "visa", "mastercard", "paypal", "airbnb", "uber", "grab", "gojek", "shopee", "tokopedia",
        "bukalapak", "traveloka", "blibli", "ovo", "gopay", "linkaja", "qris", "telkom", "telkomsel",
        "indosat", "pertamina", "mandiri", "bca", "bri", "bni", "bsi", "cimb", "maybank",
        "android", "chrome", "gmail", "firebase", "gemini", "flutter", "kotlin", "python", "swift",
        "docker", "kubernetes", "linux", "windows", "excel", "outlook", "slack", "notion", "figma",
        "canva", "adobe", "photoshop", "netflix", "spotify", "instagram", "facebook", "telegram",
        "whatsapp", "youtube", "tiktok", "zoom", "reddit", "wikipedia", "twitter", "starbucks",
        "nike", "adidas", "toyota", "honda", "suzuki", "yamaha", "bmw", "mercedes", "boeing", "airbus",
        // Indonesian cities, islands, regions
        "jakarta", "surabaya", "bandung", "medan", "semarang", "makassar", "palembang", "denpasar",
        "bali", "yogyakarta", "jogjakarta", "malang", "bogor", "depok", "tangerang", "bekasi",
        "batam", "pekanbaru", "padang", "banjarmasin", "balikpapan", "samarinda", "manado",
        "pontianak", "jayapura", "lombok", "sumatra", "sumatera", "kalimantan", "sulawesi",
        "papua", "nusantara", "indonesia", "aceh", "lampung", "banten", "jambi", "riau", "maluku",
        // Major world cities & places prone to literal translation
        "new york", "los angeles", "san francisco", "las vegas", "new jersey", "new orleans",
        "new delhi", "hong kong", "kuala lumpur", "ho chi minh", "buenos aires", "rio de janeiro",
        "cape town", "abu dhabi", "tel aviv", "silicon valley", "mount everest", "mount fuji",
        "central park", "wall street", "white house", "united states", "united kingdom",
        "tokyo", "kyoto", "osaka", "seoul", "busan", "beijing", "shanghai", "shenzhen", "taipei",
        "singapore", "bangkok", "manila", "hanoi", "london", "paris", "berlin", "munich",
        "frankfurt", "amsterdam", "madrid", "barcelona", "rome", "milan", "zurich", "geneva",
        "vienna", "sydney", "melbourne", "toronto", "vancouver", "dubai", "riyadh", "doha",
        "istanbul", "cairo"
    )

    private val KNOWN_MULTIWORD_ENTITIES: List<String> = KNOWN_ENTITIES
        .filter { ' ' in it }
        .sortedByDescending { it.length }

    private val KNOWN_ACRONYMS: Set<String> = setOf(
        "API", "PDF", "URL", "SQL", "HTML", "CSS", "JSON", "XML", "SDK", "CPU", "GPU", "RAM",
        "SSD", "USB", "HDMI", "GPS", "NFC", "QR", "AI", "ML", "LLM", "NLP", "OCR", "TTS", "STT",
        "CEO", "CTO", "CFO", "COO", "CMO", "HRD", "KPI", "ROI", "B2B", "B2C", "SLA", "SOP", "NDA",
        "VAT", "PPN", "NPWP", "KTP", "SIM", "BPJS", "OJK", "WHO", "UN", "UNESCO", "NASA", "NATO",
        "ASEAN", "EU", "USA", "UK", "UAE", "USD", "IDR", "EUR", "GBP", "JPY", "SGD", "MYR", "AUD",
        "GDPR", "HTTP", "HTTPS", "SSH", "VPN", "DNS", "TCP", "UDP", "UI", "UX", "QA", "IT", "PT",
        "CV", "PLN", "KAI", "BRI", "BNI", "BCA", "BSI", "CIMB", "MT"
    )

    private val NON_ACRONYM_ALL_CAPS: Set<String> = setOf(
        "OR", "AND", "NO", "NOT", "IN", "ON", "AT", "TO", "OF", "IF", "AS", "BY", "IS", "BE",
        "WE", "HE", "ME", "US", "UP", "SO", "DO", "GO", "AN", "ALL", "FOR", "THE", "YES", "END",
        "NEW", "OLD", "BIG", "TOP", "LOW", "NET", "TAX", "FEE", "QTY", "SUM", "AVG", "MIN", "MAX",
        "DI", "KE", "YA", "DAN", "INI", "ITU", "ADA", "NON", "PER", "HAL", "TGL", "NO", "RP"
    )

    private val CONNECTORS: Set<String> = setOf(
        "of", "the", "and", "de", "la", "del", "van", "von", "bin", "binti", "al", "dan", "di"
    )

    // Words that frequently appear capitalized in sentences, dates, or headings and SHOULD be translated
    private val COMMON_NON_PROPER_WORDS: Set<String> = setOf(
        // Pronouns, determiners, conjunctions, common starters (EN + ID)
        "i", "i'm", "i've", "i'll", "i'd", "the", "a", "an", "this", "that", "these", "those",
        "here", "there", "where", "when", "what", "which", "who", "whom", "whose", "why", "how",
        "if", "unless", "although", "however", "therefore", "moreover", "furthermore", "meanwhile",
        "because", "since", "while", "during", "before", "after", "above", "below", "between",
        "under", "over", "through", "into", "onto", "from", "with", "without", "about", "against",
        "please", "thank", "thanks", "hello", "dear", "sincerely", "regards", "best", "welcome",
        "yes", "no", "not", "all", "some", "many", "most", "each", "every", "both", "few", "more",
        "other", "another", "such", "only", "own", "same", "also", "very", "just", "now", "then",
        "today", "tomorrow", "yesterday", "always", "never", "often", "sometimes", "still",
        "we", "you", "they", "he", "she", "it", "our", "your", "their", "his", "her", "its",
        "saya", "aku", "kami", "kita", "anda", "kamu", "mereka", "dia", "ia", "beliau",
        "ini", "itu", "yang", "dan", "atau", "tetapi", "namun", "karena", "sebab", "jika",
        "apabila", "ketika", "saat", "sebelum", "sesudah", "setelah", "selama", "untuk", "bagi",
        "dari", "pada", "dalam", "dengan", "tanpa", "oleh", "tentang", "terhadap", "antara",
        "melalui", "menuju", "hingga", "sampai", "sebagai", "seperti", "bahwa", "agar", "supaya",
        "mohon", "silakan", "terima", "kasih", "halo", "hormat", "salam", "selamat", "pagi",
        "siang", "sore", "malam", "hari", "besok", "kemarin", "sekarang", "semua", "setiap",
        "beberapa", "banyak", "sedikit", "lebih", "kurang", "sangat", "hanya", "juga", "sudah",
        "belum", "akan", "sedang", "dapat", "bisa", "harus", "wajib", "perlu", "boleh", "tidak",
        // Days & months (EN + ID + ES + FR)
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september",
        "october", "november", "december",
        "senin", "selasa", "rabu", "kamis", "jumat", "sabtu", "minggu",
        "januari", "februari", "maret", "mei", "juni", "juli", "agustus", "oktober", "desember",
        "lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo",
        "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
        // Common document labels, business nouns & heading terms
        "total", "subtotal", "grand", "amount", "price", "cost", "fee", "fees", "rate", "tax",
        "discount", "balance", "due", "paid", "unpaid", "net", "gross", "cash", "credit", "debit",
        "date", "time", "year", "month", "week", "day", "period", "deadline", "schedule",
        "page", "pages", "chapter", "section", "part", "appendix", "index", "table", "figure",
        "chart", "graph", "diagram", "list", "item", "items", "unit", "units", "quantity", "qty",
        "summary", "overview", "introduction", "background", "conclusion", "recommendations",
        "objective", "objectives", "purpose", "scope", "method", "methodology", "results",
        "discussion", "analysis", "report", "executive", "annual", "quarterly", "monthly",
        "weekly", "daily", "financial", "budget", "revenue", "profit", "loss", "growth", "sales",
        "invoice", "receipt", "bill", "statement", "contract", "agreement", "proposal", "quote",
        "quotation", "order", "purchase", "delivery", "shipping", "billing", "payment", "refund",
        "document", "file", "form", "application", "certificate", "letter", "memo", "notice",
        "policy", "privacy", "terms", "conditions", "guidelines", "manual", "guide", "handbook",
        "name", "title", "subject", "address", "phone", "telephone", "mobile", "fax", "email",
        "website", "contact", "company", "organization", "department", "division", "team", "office",
        "branch", "headquarters", "location", "city", "country", "state", "province", "region",
        "customer", "client", "vendor", "supplier", "partner", "member", "user", "employee",
        "staff", "manager", "director", "president", "chairman", "officer", "admin", "support",
        "service", "services", "product", "products", "project", "program", "plan", "strategy",
        "system", "platform", "network", "server", "database", "account", "profile", "settings",
        "status", "active", "inactive", "pending", "approved", "rejected", "completed", "draft",
        "final", "confidential", "internal", "public", "private", "general", "standard", "special",
        "important", "warning", "caution", "note", "notes", "remark", "remarks", "comment",
        "comments", "description", "details", "detail", "information", "info", "data", "record",
        "number", "code", "reference", "ref", "signature", "signed", "authorized", "verified",
        "halaman", "bab", "bagian", "lampiran", "daftar", "tabel", "gambar", "grafik", "bagan",
        "ringkasan", "ikhtisar", "pendahuluan", "latar", "belakang", "kesimpulan", "saran",
        "tujuan", "ruang", "lingkup", "metode", "hasil", "pembahasan", "analisis", "laporan",
        "tahunan", "bulanan", "mingguan", "harian", "keuangan", "anggaran", "pendapatan", "laba",
        "rugi", "penjualan", "faktur", "tagihan", "kwitansi", "struk", "kontrak", "perjanjian",
        "dokumen", "berkas", "formulir", "sertifikat", "surat", "pengumuman", "kebijakan",
        "syarat", "ketentuan", "panduan", "pedoman", "nama", "judul", "perihal", "alamat",
        "telepon", "kontak", "perusahaan", "organisasi", "departemen", "divisi", "tim", "kantor",
        "cabang", "lokasi", "kota", "negara", "provinsi", "wilayah", "pelanggan", "klien",
        "pemasok", "mitra", "anggota", "pengguna", "karyawan", "pegawai", "manajer", "direktur",
        "presiden", "ketua", "layanan", "produk", "proyek", "program", "rencana", "strategi",
        "sistem", "akun", "profil", "pengaturan", "aktif", "selesai", "disetujui", "ditolak",
        "penting", "peringatan", "catatan", "keterangan", "deskripsi", "rincian", "informasi",
        "nomor", "kode", "referensi", "tanda", "tangan", "jumlah", "harga", "biaya", "tarif",
        "pajak", "diskon", "saldo", "lunas", "tanggal", "waktu", "tahun", "bulan", "pekan",
        "pembayaran", "pengiriman", "pesanan", "pembelian", "persetujuan", "pengesahan"
    )

    fun protect(
        text: String,
        sourceLangCode: String,
        customGlossaryTerms: List<String> = emptyList(),
        preserveProperNouns: Boolean = true
    ): ProtectedTextPlan {
        if (text.isBlank()) {
            return ProtectedTextPlan(
                prefix = PLACEHOLDER_PREFIX_CANDIDATES.first(),
                maskedText = text,
                placeholders = emptyList(),
                detectedTerms = emptyList(),
                skipTranslation = true
            )
        }

        val prefix = PLACEHOLDER_PREFIX_CANDIDATES.firstOrNull { candidate ->
            !text.contains(candidate, ignoreCase = true)
        } ?: "ZQXQ"

        val claimed = BooleanArray(text.length)
        val matches = mutableListOf<SpanMatch>()

        fun tryClaim(start: Int, end: Int) {
            if (start < 0 || end <= start || end > text.length) return
            // Trim trailing possessive "'s" / "’s" so NMT translates possessive grammar naturally
            var adjEnd = end
            if (adjEnd - start > 2) {
                val tail2 = text.substring(adjEnd - 2, adjEnd)
                if (tail2.equals("'s", ignoreCase = true) || tail2.equals("’s", ignoreCase = true)) {
                    adjEnd -= 2
                }
            }
            while (adjEnd > start && text[adjEnd - 1] in charArrayOf('.', ',', ';', ':', ')', ']', '}', '"', '\'', '’')) {
                // Keep trailing dot for known abbreviations like Inc., Ltd., Tbk., Corp., St., Mr., Dr.
                if (text[adjEnd - 1] == '.') {
                    val sub = text.substring(start, adjEnd)
                    if (sub.endsWith("Inc.", true) || sub.endsWith("Ltd.", true) ||
                        sub.endsWith("Tbk.", true) || sub.endsWith("Corp.", true) ||
                        sub.endsWith("Co.", true) || sub.endsWith("S.A.", true) ||
                        sub.endsWith("B.V.", true) || sub.endsWith("Pte.", true) ||
                        sub.endsWith("Bhd.", true)
                    ) {
                        break
                    }
                }
                adjEnd--
            }
            if (adjEnd <= start) return
            for (i in start until adjEnd) {
                if (claimed[i]) return
            }
            val snippet = text.substring(start, adjEnd).trim()
            if (snippet.length < 2) return
            for (i in start until adjEnd) {
                claimed[i] = true
            }
            matches += SpanMatch(start, adjEnd, snippet)
        }

        // Priority 1: Explicit user custom glossary terms (word-boundary safe for alphanumeric terms)
        for (term in customGlossaryTerms) {
            val escaped = Regex.escape(term)
            val prefixBoundary = if (term.first().isLetterOrDigit()) "\\b" else ""
            val suffixBoundary = if (term.last().isLetterOrDigit()) "\\b" else ""
            val regex = Regex("$prefixBoundary$escaped$suffixBoundary", RegexOption.IGNORE_CASE)
            regex.findAll(text).forEach { m ->
                tryClaim(m.range.first, m.range.last + 1)
            }
        }

        if (preserveProperNouns) {
            // Priority 2: Emails, URLs, domains, handles
            EMAIL_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }
            URL_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }
            DOMAIN_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }
            HANDLE_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }

            // Priority 3: Technical codes & CamelCase brand/software names
            TECH_CODE_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }
            MIXED_CASE_BRAND_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }

            // Priority 4: Organization & place prefix/suffix entities (PT Nusantara, Apple Inc., Mount Fuji)
            ORG_PREFIX_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }
            ORG_SUFFIX_REGEX.findAll(text).forEach { tryClaim(it.range.first, it.range.last + 1) }

            // Priority 5: Person names following titles/honorifics (Dr. Sarah Chen, Bapak Budi Santoso)
            HONORIFIC_NAME_REGEX.findAll(text).forEach { match ->
                val nameGroup = match.groups[1] ?: return@forEach
                tryClaim(nameGroup.range.first, nameGroup.range.last + 1)
            }

            // Priority 6: Known multi-word places/entities (San Francisco, New York, Kuala Lumpur)
            for (entity in KNOWN_MULTIWORD_ENTITIES) {
                val regex = Regex("\\b${Regex.escape(entity)}\\b", RegexOption.IGNORE_CASE)
                regex.findAll(text).forEach { m ->
                    // Match when capitalized in text (or ALL CAPS) so "new york" / "New York" is protected
                    if (m.value.first().isUpperCase()) {
                        tryClaim(m.range.first, m.range.last + 1)
                    }
                }
            }

            // Analyze casing profile of this text block to avoid breaking Title Case or ALL-CAPS headings
            val allWords = WORD_TOKEN_REGEX.findAll(text).toList()
            val isAllCapsText = text.any { it.isLetter() } && text.none { it.isLowerCase() }

            // Priority 7: Known single-word brands/cities & technical acronyms
            for (wordMatch in allWords) {
                val word = wordMatch.value
                val lower = word.lowercase(Locale.ROOT)
                val start = wordMatch.range.first
                val end = wordMatch.range.last + 1
                if (word.first().isUpperCase() && lower in KNOWN_ENTITIES) {
                    // For words like "apple" / "target" / "shell" / "meta" / "word" / "excel" / "drive":
                    // Protect when capitalized (and not an all-caps heading where every word is uppercase)
                    if (!isAllCapsText) {
                        tryClaim(start, end)
                    }
                }
            }

            if (!isAllCapsText) {
                ACRONYM_REGEX.findAll(text).forEach { m ->
                    val token = m.value
                    if (token in KNOWN_ACRONYMS || (token.length in 2..5 && token !in NON_ACRONYM_ALL_CAPS)) {
                        tryClaim(m.range.first, m.range.last + 1)
                    }
                }
            }

            // Detect Title Case headings using only UNCLAIMED content words so entity-rich sentences
            // (which end with '.' or contain lowercase verbs/prepositions) still protect person names.
            val trimmedEnd = text.trimEnd()
            val hasSentenceTerminator = trimmedEnd.endsWith(".") || trimmedEnd.endsWith("?") || trimmedEnd.endsWith("!")
            val unclaimedContentWords = allWords.filter { m ->
                m.value.length >= 4 && (m.range.first..m.range.last).none { claimed[it] }
            }
            val capitalizedUnclaimed = unclaimedContentWords.count { it.value.first().isUpperCase() }
            val isTitleCaseHeading = !hasSentenceTerminator &&
                unclaimedContentWords.size >= 3 &&
                (capitalizedUnclaimed.toFloat() / unclaimedContentWords.size.toFloat()) >= 0.80f

            // Priority 8: Context-aware Capitalized Proper Noun Phrases (skip in German where all nouns are capitalized,
            // and skip in Title Case / ALL-CAPS headings)
            val isGerman = sourceLangCode == TranslateLanguage.GERMAN
            if (!isGerman && !isAllCapsText && !isTitleCaseHeading && allWords.isNotEmpty()) {
                detectCapitalizedProperNounPhrases(text, allWords, ::tryClaim)
            }
        }

        if (matches.isEmpty()) {
            return ProtectedTextPlan(
                prefix = prefix,
                maskedText = text,
                placeholders = emptyList(),
                detectedTerms = emptyList(),
                skipTranslation = text.none { it.isLetter() }
            )
        }

        // Sort spans left-to-right and build masked string + placeholder map
        val sortedMatches = matches.sortedBy { it.start }
        val sb = StringBuilder(text.length + sortedMatches.size * 4)
        val placeholders = mutableListOf<PlaceholderEntry>()
        val detectedTerms = linkedSetOf<String>()
        var cursor = 0

        sortedMatches.forEachIndexed { idx, span ->
            if (span.start > cursor) {
                sb.append(text, cursor, span.start)
            }
            val token = "${prefix}${idx.toString().padStart(2, '0')}"
            sb.append(token)
            placeholders += PlaceholderEntry(
                index = idx,
                token = token,
                originalText = span.text
            )
            detectedTerms += span.text
            cursor = span.end
        }
        if (cursor < text.length) {
            sb.append(text, cursor, text.length)
        }

        val masked = sb.toString()
        // Check if anything translatable remains outside placeholders
        var residual = masked
        for (entry in placeholders) {
            residual = residual.replace(entry.token, "")
        }
        val skipTranslation = residual.none { it.isLetter() }

        return ProtectedTextPlan(
            prefix = prefix,
            maskedText = masked,
            placeholders = placeholders,
            detectedTerms = detectedTerms.toList(),
            skipTranslation = skipTranslation
        )
    }

    fun restore(translatedText: String, plan: ProtectedTextPlan): String {
        if (plan.placeholders.isEmpty()) return translatedText
        var working = translatedText
        val prefixPattern = plan.prefix.toCharArray().joinToString("\\s*") { Regex.escape(it.toString()) }
        for (entry in plan.placeholders) {
            // Tolerate NMT spacing/casing artifacts like "zqx00", "ZQX 00", "ZQX-00", "ZQX0"
            val idxStr = entry.index.toString()
            val regex = Regex(
                """(?i)\b$prefixPattern[\s-]*0*$idxStr\b"""
            )
            working = regex.replace(working, Regex.escapeReplacement(entry.originalText))
        }
        return working.replace(Regex(" {2,}"), " ").trim()
    }

    private fun detectCapitalizedProperNounPhrases(
        text: String,
        words: List<MatchResult>,
        claim: (Int, Int) -> Unit
    ) {
        var i = 0
        while (i < words.size) {
            val current = words[i]
            val wordText = current.value
            val isProperCandidate = isCapitalizedProperWord(wordText)
            if (!isProperCandidate) {
                i++
                continue
            }

            val atSentenceStart = isAtSentenceStart(text, current.range.first)

            // Greedily collect contiguous proper noun phrase (e.g. "Budi Santoso", "Sarah Marie Green", "Bank of America")
            var endIdx = i
            var j = i + 1
            while (j < words.size) {
                val prev = words[j - 1]
                val next = words[j]
                val between = text.substring(prev.range.last + 1, next.range.first)
                if (between.any { it !in charArrayOf(' ', '\t', '-', '&') } || between.length > 3) {
                    break
                }
                val nextText = next.value
                val nextLower = nextText.lowercase(Locale.ROOT)
                if (isCapitalizedProperWord(nextText)) {
                    endIdx = j
                    j++
                } else if (nextLower in CONNECTORS && j + 1 < words.size) {
                    val afterConn = words[j + 1]
                    val betweenConn = text.substring(next.range.last + 1, afterConn.range.first)
                    if (betweenConn == " " && isCapitalizedProperWord(afterConn.value)) {
                        endIdx = j + 1
                        j += 2
                    } else {
                        break
                    }
                } else {
                    break
                }
            }

            val phraseWordCount = endIdx - i + 1
            val startPos = current.range.first
            val endPos = words[endIdx].range.last + 1

            if (!atSentenceStart) {
                // Mid-sentence capitalized word or phrase not in stoplist -> protect!
                claim(startPos, endPos)
            } else if (phraseWordCount >= 2) {
                // Sentence-initial multi-word proper name (e.g., "Budi Santoso works at...", "John Smith")
                // Only protect if NONE of the constituent words (outside connectors) is in common non-proper words
                val allClean = (i..endIdx).all { idx ->
                    val w = words[idx].value.lowercase(Locale.ROOT)
                    w in CONNECTORS || w !in COMMON_NON_PROPER_WORDS
                }
                if (allClean) {
                    claim(startPos, endPos)
                }
            }

            i = endIdx + 1
        }
    }

    private fun isCapitalizedProperWord(word: String): Boolean {
        if (word.length < 2) return false
        if (!word.first().isUpperCase()) return false
        // Must have at least one lowercase char (pure acronyms handled separately)
        if (word.none { it.isLowerCase() }) return false
        val base = word
            .removeSuffix("'s")
            .removeSuffix("’s")
            .lowercase(Locale.ROOT)
        if (base.length < 2) return false
        return base !in COMMON_NON_PROPER_WORDS
    }

    private fun isAtSentenceStart(text: String, offset: Int): Boolean {
        if (offset <= 0) return true
        var pos = offset - 1
        while (pos >= 0 && text[pos].isWhitespace()) {
            if (text[pos] == '\n' || text[pos] == '\r') return true
            pos--
        }
        if (pos < 0) return true
        val prevChar = text[pos]
        return prevChar in charArrayOf('.', '!', '?', ':', ';', '(', '[', '{', '"', '\'', '“', '‘', '•', '-', '—', '–', '/')
    }
}
