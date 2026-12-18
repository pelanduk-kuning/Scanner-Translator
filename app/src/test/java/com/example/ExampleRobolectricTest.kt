package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GoogleMtTranslationEngine
import com.example.ai.ProperNounProtector
import com.example.data.DailyTokenQuotaManager
import com.example.model.ScanFilterType
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.example.pdf.PdfEngine
import com.example.scanner.ImageEnhancer
import com.example.ui.components.formatHistoryPageBadge
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import com.example.util.computeVoiceTuning
import com.example.util.resolveTtsLocale
import com.example.util.splitForNaturalSpeech
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Scanner Translator", appName)
  }

  @Test
  fun `reconstructTranslatedPage handles tiny bounding boxes without crashing`() = runTest {
    val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
    val tinyBlock = TranslatedTextBlock(
      originalText = "Q1",
      translatedText = "Kuartal 1",
      yMin = 995f,
      xMin = 990f,
      yMax = 1000f,
      xMax = 1000f,
      fontStyle = TextFontStyle.SANS,
      isBold = false,
      isItalic = false,
      alignment = TextAlignStyle.LEFT
    )

    val result = PdfEngine.reconstructTranslatedPage(
      originalBitmap = bitmap,
      blocks = listOf(tinyBlock),
      preserveLayout = true,
      preserveTypography = true
    )

    assertEquals(400, result.width)
    assertEquals(600, result.height)
    assertFalse(result.isRecycled)
  }

  @Test
  fun `image enhancer handles rotation and magic filter`() {
    val raw = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
    val processed = ImageEnhancer.applyScanFilter(raw, 90, ScanFilterType.MAGIC)

    assertEquals(80, processed.width)
    assertEquals(120, processed.height)
    assertFalse(processed.isRecycled)
  }

  @Test
  fun `image enhancer handles grayscale and original filters across rotations`() {
    val raw = Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888)
    val gray = ImageEnhancer.applyScanFilter(raw, 180, ScanFilterType.GRAYSCALE)
    val original = ImageEnhancer.applyScanFilter(raw, 270, ScanFilterType.ORIGINAL)

    assertEquals(100, gray.width)
    assertEquals(60, gray.height)
    assertFalse(gray.isRecycled)

    assertEquals(60, original.width)
    assertEquals(100, original.height)
    assertFalse(original.isRecycled)
  }

  @Test
  fun `history badge formats document pages and voice records without duplicate prefixes`() {
    assertEquals("Hal 1", formatHistoryPageBadge("Hal 1", 1))
    assertEquals("Hal 1-3 • 3 Hal", formatHistoryPageBadge("Hal 1-3", 3))
    assertEquals("Hal 2-4 • 3 Hal", formatHistoryPageBadge("2-4", 3))
    assertEquals("Speech-to-Text", formatHistoryPageBadge("Speech-to-Text", 1))
    assertEquals("Text-to-Speech", formatHistoryPageBadge("Text-to-Speech", 1))
    assertEquals("4 giliran bicara", formatHistoryPageBadge("4 giliran bicara", 1))
  }

  @Test
  fun `resolveTtsLocale maps Indonesian English Japanese and Arabic accurately`() {
    assertEquals("id", resolveTtsLocale("Indonesian").language)
    assertEquals("en", resolveTtsLocale("English").language)
    assertEquals("ja", resolveTtsLocale("Japanese").language)
    assertEquals("ar", resolveTtsLocale("Arabic").language)
  }

  @Test
  fun `daily token quota tracks usage savings and auto resets on new day`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = context.getSharedPreferences("test_quota_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()

    val manager = DailyTokenQuotaManager(prefs = prefs, dailyLimit = 10_000)
    manager.refreshIfNewDay("2026-12-14")

    manager.recordGeminiTokensUsed(3_500, todayKey = "2026-12-14")
    manager.recordGoogleMtSaved(3_200, todayKey = "2026-12-14")

    val sameDay = manager.quotaState.value
    assertEquals(3_500, sameDay.usedTokens)
    assertEquals(6_500, sameDay.remainingTokens)
    assertEquals(3_200, sameDay.savedTokensByGoogleMt)
    assertEquals(1, sameDay.googleMtTranslationsToday)
    assertTrue(manager.hasGeminiQuotaRemaining("2026-12-14"))

    // Simulate next calendar day -> quota automatically renews to full 10,000
    val didReset = manager.refreshIfNewDay("2026-12-15")
    assertTrue(didReset)

    val nextDay = manager.quotaState.value
    assertEquals("2026-12-15", nextDay.dateKey)
    assertEquals(0, nextDay.usedTokens)
    assertEquals(10_000, nextDay.remainingTokens)
    assertEquals(0, nextDay.savedTokensByGoogleMt)
    assertEquals(0, nextDay.googleMtTranslationsToday)
  }

  @Test
  fun `google mt maps all supported languages and protects custom glossary terms`() {
    assertEquals(TranslateLanguage.INDONESIAN, GoogleMtTranslationEngine.toMlKitLanguageCode("Indonesian"))
    assertEquals(TranslateLanguage.ENGLISH, GoogleMtTranslationEngine.toMlKitLanguageCode("English"))
    assertEquals(TranslateLanguage.JAPANESE, GoogleMtTranslationEngine.toMlKitLanguageCode("Japanese"))
    assertEquals(TranslateLanguage.KOREAN, GoogleMtTranslationEngine.toMlKitLanguageCode("Korean"))
    assertEquals(TranslateLanguage.CHINESE, GoogleMtTranslationEngine.toMlKitLanguageCode("Mandarin Chinese"))
    assertEquals(TranslateLanguage.ARABIC, GoogleMtTranslationEngine.toMlKitLanguageCode("Arabic"))

    assertTrue(GoogleMtTranslationEngine.isLatinOcrSupported("English"))
    assertTrue(GoogleMtTranslationEngine.isLatinOcrSupported("Indonesian"))
    assertFalse(GoogleMtTranslationEngine.isLatinOcrSupported("Japanese"))
    assertFalse(GoogleMtTranslationEngine.isLatinOcrSupported("Arabic"))

    val terms = GoogleMtTranslationEngine.parseGlossaryTerms("PT Nusantara, ISO-9001, Jakarta")
    val (masked, map) = GoogleMtTranslationEngine.maskGlossaryTerms(
      "Laporan PT Nusantara standar ISO-9001 di Jakarta.",
      terms
    )
    assertFalse(masked.contains("PT Nusantara"))
    assertFalse(masked.contains("ISO-9001"))

    val restored = GoogleMtTranslationEngine.restoreGlossaryTerms(masked.lowercase(), map)
    assertTrue(restored.contains("PT Nusantara"))
    assertTrue(restored.contains("ISO-9001"))
    assertTrue(restored.contains("Jakarta"))
  }

  @Test
  fun `proper noun protector preserves people companies cities brands and codes for google mt`() {
    val input = "Yesterday, Budi Santoso visited Apple Inc. in San Francisco to review ISO-9001 with Dr. Sarah Green via WhatsApp."
    val plan = ProperNounProtector.protect(
      text = input,
      sourceLangCode = TranslateLanguage.ENGLISH,
      preserveProperNouns = true
    )

    assertFalse(plan.skipTranslation)
    assertTrue(plan.detectedTerms.contains("Budi Santoso"))
    assertTrue(plan.detectedTerms.contains("Apple Inc."))
    assertTrue(plan.detectedTerms.contains("San Francisco"))
    assertTrue(plan.detectedTerms.contains("ISO-9001"))
    assertTrue(plan.detectedTerms.contains("Sarah Green"))
    assertTrue(plan.detectedTerms.contains("WhatsApp"))
    assertFalse(plan.maskedText.contains("Budi Santoso"))
    assertFalse(plan.maskedText.contains("Apple Inc."))
    assertFalse(plan.maskedText.contains("San Francisco"))
    // Common sentence words remain translatable
    assertTrue(plan.maskedText.contains("Yesterday"))
    assertTrue(plan.maskedText.contains("visited"))

    // Simulate NMT distorting placeholder casing and spacing ("zqx 00")
    val simulatedNmtOutput = plan.maskedText
      .replace("Yesterday", "Kemarin")
      .replace("visited", "mengunjungi")
      .replace(" in ", " di ")
      .replace("to review", "untuk meninjau")
      .replace("with", "bersama")
      .replace("ZQX00", "zqx 00")
    val restored = ProperNounProtector.restore(simulatedNmtOutput, plan)

    assertTrue(restored.contains("Budi Santoso"))
    assertTrue(restored.contains("Apple Inc."))
    assertTrue(restored.contains("San Francisco"))
    assertTrue(restored.contains("ISO-9001"))
    assertTrue(restored.contains("Sarah Green"))
    assertTrue(restored.contains("WhatsApp"))
    assertTrue(restored.contains("Kemarin"))
  }

  @Test
  fun `proper noun protector skips standalone proper nouns and handles headings possessives and german safely`() {
    // Standalone proper noun -> skip NMT completely
    val standalone = ProperNounProtector.protect("PT Nusantara Tbk", TranslateLanguage.INDONESIAN)
    assertTrue(standalone.skipTranslation)
    assertTrue(standalone.detectedTerms.contains("PT Nusantara Tbk"))

    // Title Case heading -> translate heading words, still protect company name
    val heading = ProperNounProtector.protect("Quarterly Financial Report for PT Nusantara", TranslateLanguage.ENGLISH)
    assertTrue(heading.maskedText.contains("Quarterly"))
    assertTrue(heading.maskedText.contains("Financial"))
    assertTrue(heading.maskedText.contains("Report"))
    assertFalse(heading.maskedText.contains("PT Nusantara"))

    // Possessive 's -> protect proper noun cleanly without swallowing 's
    val possessive = ProperNounProtector.protect("We reviewed Apple's new policy.", TranslateLanguage.ENGLISH)
    assertTrue(possessive.detectedTerms.contains("Apple"))
    assertTrue(possessive.maskedText.contains("'s new policy"))

    // Common dates & labels should NOT be masked
    val common = ProperNounProtector.protect("Total Amount due on Monday, January 15.", TranslateLanguage.ENGLISH)
    assertTrue(common.detectedTerms.isEmpty())

    // Word boundary check: "AI" glossary term must not corrupt "said" or "rain"
    val boundary = ProperNounProtector.protect(
      text = "He said it will rain while testing AI models.",
      sourceLangCode = TranslateLanguage.ENGLISH,
      customGlossaryTerms = listOf("AI"),
      preserveProperNouns = false
    )
    assertTrue(boundary.maskedText.contains("said"))
    assertTrue(boundary.maskedText.contains("rain"))
    assertEquals(1, boundary.placeholders.size)

    // German common nouns should remain translatable while brands/cities are protected
    val german = ProperNounProtector.protect("Das Haus in Berlin gehört Siemens GmbH.", TranslateLanguage.GERMAN)
    assertTrue(german.maskedText.contains("Haus"))
    assertFalse(german.maskedText.contains("Berlin"))
    assertFalse(german.maskedText.contains("Siemens GmbH"))
  }

  @Test
  fun `registration bonus adds extra tokens once per user and persists across daily reset`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = context.getSharedPreferences("test_registration_bonus_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()

    val manager = DailyTokenQuotaManager(prefs = prefs, dailyLimit = 100_000)
    manager.setActiveAccount("user-123", "user-123@gmail.com", "2026-12-14")
    manager.refreshIfNewDay("2026-12-14")
    assertEquals(100_000, manager.quotaState.value.totalLimit)

    // First registration claim for user-123 awards +50,000 bonus tokens
    val firstAward = manager.grantRegistrationBonus("user-123", todayKey = "2026-12-14")
    assertTrue(firstAward)
    assertTrue(manager.hasClaimedRegistrationBonus("user-123"))
    assertEquals(50_000, manager.quotaState.value.registrationBonusTokens)
    assertEquals(150_000, manager.quotaState.value.totalLimit)
    assertEquals(150_000, manager.quotaState.value.remainingTokens)

    // Duplicate claim for same user is rejected
    val secondAward = manager.grantRegistrationBonus("user-123", todayKey = "2026-12-14")
    assertFalse(secondAward)
    assertEquals(150_000, manager.quotaState.value.totalLimit)

    // Consume tokens and roll over to next day -> used resets, bonus stays active
    manager.recordGeminiTokensUsed(12_000, todayKey = "2026-12-14")
    assertEquals(138_000, manager.quotaState.value.remainingTokens)

    assertTrue(manager.refreshIfNewDay("2026-12-15"))
    assertEquals(0, manager.quotaState.value.usedTokens)
    assertEquals(50_000, manager.quotaState.value.registrationBonusTokens)
    assertEquals(150_000, manager.quotaState.value.remainingTokens)
  }

  @Test
  fun `natural voice tone and lugas style compute balanced prosody and split multi-sentence speech`() {
    val naturalLugas = computeVoiceTuning(
      tone = TtsVoiceTone.NATURAL,
      style = TtsVoiceStyle.LUGAS,
      baseSpeechRate = 1.0f
    )
    assertTrue(naturalLugas.useNaturalPauses)
    assertTrue(naturalLugas.pitch in 0.90f..1.00f)
    assertTrue(naturalLugas.speechRate in 0.98f..1.05f)

    val normalLugas = computeVoiceTuning(
      tone = TtsVoiceTone.NORMAL,
      style = TtsVoiceStyle.LUGAS,
      baseSpeechRate = 1.0f
    )
    assertFalse(normalLugas.useNaturalPauses)
    assertTrue(normalLugas.speechRate > 1.0f)

    val segments = splitForNaturalSpeech(
      "Selamat pagi Bapak dan Ibu sekalian. Hari ini kita membahas laporan kuartal pertama! Apakah semua data sudah siap?"
    )
    assertEquals(3, segments.size)
    assertTrue(segments[0].endsWith("."))
    assertTrue(segments[1].endsWith("!"))
    assertTrue(segments[2].endsWith("?"))
  }
}
