package com.example

import com.example.util.GlossaryMapRule
import com.example.util.ProtectedTermRule
import com.example.util.parseGlossaryRules
import com.example.util.validateGlossary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryValidatorUnitTest {

    @Test
    fun validateGlossary_returnsPassWhenAllProtectedTermsAndMappingsMatch() {
        val result = validateGlossary(
            sourceText = "Deploy the Gemini AI model using Cloud Run for machine learning.",
            translatedText = "Terapkan model Gemini AI menggunakan Cloud Run untuk pembelajaran mesin.",
            protectedTerms = listOf(
                ProtectedTermRule(term = "Gemini AI", caseSensitive = true),
                ProtectedTermRule(term = "Cloud Run", caseSensitive = true)
            ),
            glossaryMap = listOf(
                GlossaryMapRule(
                    sourceTerms = listOf("machine learning", "ML"),
                    targetTerm = "pembelajaran mesin",
                    caseSensitive = false,
                    forbiddenVariants = listOf("belajar mesin", "mesin belajar")
                )
            ),
            location = "page_1"
        )

        assertEquals("PASS", result.status)
        assertTrue(result.violations.isEmpty())
        assertNull(result.actionRequired)
    }

    @Test
    fun validateGlossary_detectsMissingProtectedTermCaseSensitively() {
        val result = validateGlossary(
            sourceText = "Connect to Firebase Firestore securely.",
            translatedText = "Hubungkan ke firebase firestore secara aman.",
            protectedTerms = listOf(
                ProtectedTermRule(term = "Firebase Firestore", caseSensitive = true)
            ),
            glossaryMap = emptyList(),
            location = "page_2"
        )

        assertEquals("REVISE", result.status)
        assertEquals(1, result.violations.size)
        val v = result.violations.first()
        assertEquals("PROTECTED_TERM_MISSING", v.code)
        assertEquals("high", v.severity)
        assertEquals("Firebase Firestore", v.expected)
        assertNull(v.found)
        assertEquals("page_2", v.location)
    }

    @Test
    fun validateGlossary_detectsGlossaryMismatchAndForbiddenVariantCaseInsensitively() {
        val result = validateGlossary(
            sourceText = "The server latency affects user throughput.",
            translatedText = "Kelambatan peladen memengaruhi kinerja pengguna.",
            protectedTerms = emptyList(),
            glossaryMap = listOf(
                GlossaryMapRule(
                    sourceTerms = listOf("latency"),
                    targetTerm = "latensi",
                    caseSensitive = false,
                    forbiddenVariants = listOf("KELAMBATAN")
                )
            )
        )

        assertEquals("REVISE", result.status)
        assertEquals(2, result.violations.size)
        assertEquals("GLOSSARY_MISMATCH", result.violations[0].code)
        assertEquals("medium", result.violations[0].severity)
        assertEquals("latensi", result.violations[0].expected)
        assertEquals("FORBIDDEN_VARIANT_USED", result.violations[1].code)
        assertEquals("KELAMBATAN", result.violations[1].found)
        assertEquals(
            "Perbaiki istilah yang tidak sesuai sebelum menampilkan atau merender materi.",
            result.actionRequired
        )
    }

    @Test
    fun parseGlossaryRules_supportsProtectedTermsMappingsAndForbiddenVariants() {
        val parsed = parseGlossaryRules(
            customGlossary = "Gemini AI\nlatency -> latensi | kelambatan, telat\nAPI Gateway = API Gateway",
            preservedNouns = listOf("Firebase", "Gemini AI")
        )

        assertEquals(listOf("Gemini AI", "Firebase"), parsed.protectedTerms.map { it.term })
        assertEquals(2, parsed.glossaryMap.size)
        assertEquals(listOf("latency"), parsed.glossaryMap[0].sourceTerms)
        assertEquals("latensi", parsed.glossaryMap[0].targetTerm)
        assertEquals(listOf("kelambatan", "telat"), parsed.glossaryMap[0].forbiddenVariants)
    }
}
