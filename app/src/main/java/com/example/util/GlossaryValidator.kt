package com.example.util

data class ProtectedTermRule(
    val term: String,
    val caseSensitive: Boolean = true,
    val allowInTranslation: Boolean = true
)

data class GlossaryMapRule(
    val sourceTerms: List<String>,
    val targetTerm: String,
    val caseSensitive: Boolean = false,
    val forbiddenVariants: List<String> = emptyList()
)

data class Violation(
    val code: String,
    val severity: String,
    val expected: String,
    val found: String?,
    val location: String
)

data class ValidationResult(
    val status: String,
    val violations: List<Violation>,
    val actionRequired: String?
)

data class ParsedGlossaryRules(
    val protectedTerms: List<ProtectedTermRule>,
    val glossaryMap: List<GlossaryMapRule>
)

fun validateGlossary(
    sourceText: String,
    translatedText: String,
    protectedTerms: List<ProtectedTermRule>,
    glossaryMap: List<GlossaryMapRule>,
    location: String = "translated_text"
): ValidationResult {
    val violations = mutableListOf<Violation>()

    fun containsTerm(text: String, keyword: String, caseSensitive: Boolean): Boolean {
        if (keyword.isBlank()) return false
        return if (caseSensitive) {
            text.contains(keyword)
        } else {
            text.contains(keyword, ignoreCase = true)
        }
    }

    // 1. Cek protected_terms
    for (rule in protectedTerms) {
        if (rule.allowInTranslation && containsTerm(sourceText, rule.term, rule.caseSensitive)) {
            if (!containsTerm(translatedText, rule.term, rule.caseSensitive)) {
                violations.add(
                    Violation(
                        code = "PROTECTED_TERM_MISSING",
                        severity = "high",
                        expected = rule.term,
                        found = null,
                        location = location
                    )
                )
            }
        }
    }

    // 2. Cek glossary_map & forbidden_variants
    for (mapRule in glossaryMap) {
        val hasSourceTerm = mapRule.sourceTerms.any { src ->
            containsTerm(sourceText, src, mapRule.caseSensitive)
        }

        if (hasSourceTerm) {
            if (!containsTerm(translatedText, mapRule.targetTerm, mapRule.caseSensitive)) {
                violations.add(
                    Violation(
                        code = "GLOSSARY_MISMATCH",
                        severity = "medium",
                        expected = mapRule.targetTerm,
                        found = null,
                        location = location
                    )
                )
            }

            for (variant in mapRule.forbiddenVariants) {
                if (containsTerm(translatedText, variant, caseSensitive = false)) {
                    violations.add(
                        Violation(
                            code = "FORBIDDEN_VARIANT_USED",
                            severity = "medium",
                            expected = mapRule.targetTerm,
                            found = variant,
                            location = location
                        )
                    )
                }
            }
        }
    }

    return if (violations.isEmpty()) {
        ValidationResult(
            status = "PASS",
            violations = emptyList(),
            actionRequired = null
        )
    } else {
        ValidationResult(
            status = "REVISE",
            violations = violations,
            actionRequired = "Perbaiki istilah yang tidak sesuai sebelum menampilkan atau merender materi."
        )
    }
}

/**
 * Parses user-defined glossary entries and detected preserved nouns into structured
 * [ProtectedTermRule] and [GlossaryMapRule] lists.
 *
 * Supported formats per line or comma/semicolon-separated token:
 * - Protected term: `Firebase` or `Gemini AI`
 * - Mapping rule: `machine learning -> pembelajaran mesin` or `cloud = komputasi awan`
 * - Optional forbidden variants after `|`: `cloud -> komputasi awan | awan, mendung`
 */
fun parseGlossaryRules(
    customGlossary: String,
    preservedNouns: List<String> = emptyList()
): ParsedGlossaryRules {
    val protected = linkedMapOf<String, ProtectedTermRule>()
    val mappings = mutableListOf<GlossaryMapRule>()

    val rawEntries = customGlossary
        .split('\n', ';')
        .flatMap { line ->
            if (line.contains("->") || line.contains("=") || line.contains("|")) {
                listOf(line)
            } else {
                line.split(',')
            }
        }
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    for (entry in rawEntries) {
        val separator = when {
            entry.contains("->") -> "->"
            entry.contains("=") -> "="
            else -> null
        }

        if (separator != null) {
            val parts = entry.split(separator, limit = 2)
            val sourcePart = parts.getOrNull(0)?.trim().orEmpty()
            val targetAndForbidden = parts.getOrNull(1)?.trim().orEmpty()
            val targetSections = targetAndForbidden.split('|', limit = 2)
            val targetTerm = targetSections.getOrNull(0)?.trim().orEmpty()
            val forbidden = targetSections.getOrNull(1)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val sourceTerms = sourcePart
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            if (sourceTerms.isNotEmpty() && targetTerm.isNotEmpty()) {
                mappings.add(
                    GlossaryMapRule(
                        sourceTerms = sourceTerms,
                        targetTerm = targetTerm,
                        caseSensitive = false,
                        forbiddenVariants = forbidden
                    )
                )
            }
        } else {
            protected.putIfAbsent(
                entry,
                ProtectedTermRule(term = entry, caseSensitive = true, allowInTranslation = true)
            )
        }
    }

    for (noun in preservedNouns) {
        val trimmed = noun.trim()
        if (trimmed.isNotEmpty()) {
            protected.putIfAbsent(
                trimmed,
                ProtectedTermRule(term = trimmed, caseSensitive = true, allowInTranslation = true)
            )
        }
    }

    return ParsedGlossaryRules(
        protectedTerms = protected.values.toList(),
        glossaryMap = mappings
    )
}
