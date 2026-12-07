package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.model.ScanFilterType
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.example.pdf.PdfEngine
import com.example.scanner.ImageEnhancer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
