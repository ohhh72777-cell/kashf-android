package com.alborai.classroom.doc

import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.data.AppDatabase
import com.alborai.classroom.data.InkStore
import com.alborai.classroom.doc.pptx.PptxPageSource
import com.alborai.classroom.ink.InkIds
import com.alborai.classroom.ink.InkItem
import com.alborai.classroom.ink.InkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class PdfAndExportTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun fixture(n: String) = File(javaClass.classLoader!!.getResource("fixtures/$n").toURI())

    @Test fun searchFindsTheRightPage() {
        val s = PdfTextSearch(ctx, fixture("worksheet.pdf"))
        val hits = s.search("discriminant")
        assertEquals(listOf(16), hits.map { it.page })
        assertEquals(40, s.search("Worksheet page").size)
        assertTrue(s.search("غير موجود").isEmpty())
    }

    @Test fun encryptedOrBrokenPdfSearchFailsGracefully() {
        // BouncyCastle is excluded on purpose: encrypted PDFs must give "no results", not a crash.
        assertTrue(PdfTextSearch(ctx, fixture("hostile/encrypted.pdf")).search("marker").isEmpty())
        assertTrue(PdfTextSearch(ctx, fixture("corrupt.pptx")).search("x").isEmpty())
        // (That BouncyCastle is absent from the shipped APK is checked on the release APK in CI.)
    }

    @Test fun arabicNormalisation() {
        assertEquals(PdfTextSearch.normalize("المعادلة"), PdfTextSearch.normalize("المعادله"))
        assertEquals(PdfTextSearch.normalize("أُسّ"), PdfTextSearch.normalize("اس"))
        assertEquals("x 12", PdfTextSearch.normalize("X  ١٢"))
        assertEquals(PdfTextSearch.normalize("ﻣﻌﺎﺩﻟﺔ"), PdfTextSearch.normalize("معادلة")) // presentation forms
    }
    // Export uses android.graphics.pdf.PdfDocument, which only exists on a real device/emulator:
    // covered by the instrumented test DeviceE2ETest.exportAnnotatedCopy.
}
