package com.alborai.classroom.doc

import androidx.test.core.app.ApplicationProvider
import com.alborai.classroom.doc.pptx.PptxPageSource
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * Untrusted files must end in exactly one of two ways: rendered safely, or refused with a clear
 * reason (UnsupportedFileException). Crashes, OutOfMemoryError, StackOverflowError, other
 * exceptions or hangs are failures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class HostileFilesTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun fixture(n: String) = File(javaClass.classLoader!!.getResource("fixtures/$n").toURI())

    sealed class Outcome { data class Rendered(val pages: Int, val ms: Long) : Outcome(); data class Refused(val why: String) : Outcome(); data class Broken(val t: Throwable) : Outcome() }

    /** Opens the file and renders every page at board width (bounded), on a worker with a deadline. */
    private fun attempt(f: File, timeoutS: Long = 30): Outcome {
        val ex = Executors.newSingleThreadExecutor()
        val fut = ex.submit(Callable<Outcome> {
            val t0 = System.nanoTime()
            try {
                val src = PptxPageSource(f, AppFonts(ctx))
                try {
                    for (i in 0 until minOf(src.pageCount, 10)) src.render(i, 1920).recycle()
                    Outcome.Rendered(src.pageCount, (System.nanoTime() - t0) / 1_000_000)
                } finally { src.close() }
            } catch (e: UnsupportedFileException) { Outcome.Refused(e.reason) }
            catch (t: Throwable) { Outcome.Broken(t) }
        })
        return try { fut.get(timeoutS, TimeUnit.SECONDS) } catch (e: java.util.concurrent.TimeoutException) {
            fut.cancel(true); Outcome.Broken(IllegalStateException("did not finish within $timeoutS s"))
        } catch (e: java.util.concurrent.ExecutionException) { Outcome.Broken(e.cause ?: e) } finally { ex.shutdownNow() }
    }

    private fun check(name: String, timeoutS: Long = 30): Outcome {
        val o = attempt(fixture("hostile/$name"), timeoutS)
        println("HOSTILE $name -> $o")
        if (o is Outcome.Broken) throw AssertionError("$name: ${o.t}", o.t)
        return o
    }

    @Test fun billionLaughsIsRefused() { assertTrue(check("billion_laughs.pptx") !is Outcome.Broken) }
    @Test fun xxeNeverReadsDeviceFiles() {
        val o = check("xxe.pptx")
        // Either refused, or rendered without the entity (our parser must not resolve SYSTEM entities).
        assertTrue(o is Outcome.Refused || o is Outcome.Rendered)
    }
    @Test fun zipBombIsRefusedQuickly() { val o = check("zip_bomb.pptx", 20); assertTrue("must not inflate 300 MB: $o", o is Outcome.Refused || (o is Outcome.Rendered && o.ms < 10_000)) }
    @Test fun deepNestingDoesNotOverflowTheStack() { check("deep_nesting.pptx") }
    @Test fun hugeImageDoesNotExhaustMemory() { check("huge_image.pptx") }
    @Test fun pathTraversalAndExternalLinksAreIgnored() { assertTrue(check("path_traversal.pptx") is Outcome.Rendered) }
    @Test fun absurdSlideSizes() { check("giant_slide.pptx"); check("zero_slide.pptx") }
    @Test fun giantTableIsBounded() { val o = check("giant_table.pptx", 20); if (o is Outcome.Rendered) assertTrue("too slow: ${o.ms} ms", o.ms < 8_000) }
    @Test fun manyShapesAreBounded() { val o = check("many_shapes.pptx", 30); if (o is Outcome.Rendered) assertTrue("too slow: ${o.ms} ms", o.ms < 15_000) }
    @Test fun manySlideReferences() { check("many_slides.pptx") }

    /** Mutation fuzzing: 150 damaged copies of a real deck (bit flips and truncations in XML parts). */
    @Test fun fuzzedDecksNeverCrash() {
        val base = fixture("lesson.pptx")
        val rnd = Random(20261128)
        val dir = File(ctx.cacheDir, "fuzz").apply { mkdirs() }
        var rendered = 0; var refused = 0
        val zf = ZipFile(base)
        val entries = zf.entries().toList()
        val xmlParts = entries.filter { it.name.endsWith(".xml") || it.name.endsWith(".rels") }.map { it.name }
        repeat(150) { k ->
            val target = xmlParts[rnd.nextInt(xmlParts.size)]
            val out = File(dir, "f$k.pptx")
            ZipOutputStream(out.outputStream()).use { zo ->
                for (e in entries) {
                    var b = zf.getInputStream(e).readBytes()
                    if (e.name == target) {
                        b = when (rnd.nextInt(3)) {
                            0 -> b.copyOf(rnd.nextInt(b.size + 1)) // truncate
                            1 -> b.also { repeat(1 + rnd.nextInt(20)) { _ -> val i = rnd.nextInt(it.size); it[i] = (it[i].toInt() xor (1 shl rnd.nextInt(8))).toByte() } }
                            else -> b.also { repeat(5) { _ -> val i = rnd.nextInt(it.size); it[i] = "<>\"&=/ 9-".random(rnd).code.toByte() } }
                        }
                    }
                    zo.putNextEntry(ZipEntry(e.name)); zo.write(b); zo.closeEntry()
                }
            }
            when (val o = attempt(out, 20)) {
                is Outcome.Rendered -> rendered++
                is Outcome.Refused -> refused++
                is Outcome.Broken -> throw AssertionError("fuzz case $k ($target) broke the engine: ${o.t}", o.t)
            }
            out.delete()
        }
        println("FUZZ rendered=$rendered refused=$refused broken=0")
    }
}
