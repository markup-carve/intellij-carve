package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The process handling and the flags, with `sh` or a stub package in the place of carve-php. */
class CarvePhpProcessTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val large = "a\n\n".repeat(100_000)

    @Before
    fun setUp() {
        assumeTrue("needs a POSIX shell", File("/bin/sh").canExecute())
    }

    private fun write(path: String, text: String): File =
        File(tmp.root, path).apply {
            parentFile.mkdirs()
            writeText(text)
        }

    private fun runScript(text: String) =
        CarvePhpConverter.toHtml(large, phpPath = "/bin/sh", scriptPath = write("render.sh", text).path)

    @Test(timeout = 30_000)
    fun outputLargerThanThePipeBufferIsRead() {
        val result = runScript("cat >/dev/null\nhead -c 300000 /dev/zero >&2\nhead -c 300000 /dev/zero\n")
        assertEquals(300_000, result.getOrThrow().length)
    }

    @Test(timeout = 30_000)
    fun outputWrittenBeforeTheInputIsReadDoesNotBlock() {
        val result = runScript("head -c 300000 /dev/zero\ncat >/dev/null\n")
        assertEquals(300_000, result.getOrThrow().length)
    }

    @Test(timeout = 30_000)
    fun aFailureReportsWhatTheProcessWrote() {
        val result = runScript("echo broken >&2\nexit 7\n")
        assertEquals("PHP exited with code 7: broken\n", result.exceptionOrNull()?.message)
    }

    @Test(timeout = 30_000)
    fun aProcessThatStopsReadingIsAFailure() {
        assertTrue(runScript("head -c 10\n").isFailure)
    }

    @Test
    fun theCliIsAlwaysToldTheRawHtmlSetting() {
        write("vendor/bin/carve", "cat >/dev/null\necho \"[$*]\"\n")
        fun flags(safe: Boolean) =
            CarvePhpConverter.toHtml("a", phpPath = "/bin/sh", workingDir = tmp.root.path, safe = safe).getOrThrow().trim()
        assertEquals("[--no-raw-html]", flags(safe = true))
        assertEquals("[--raw-html]", flags(safe = false))
    }

    /** Every 0.1 release refuses the 0.2 flags with this message and renders raw HTML without `--safe`. */
    @Test
    fun aCliOfVersion01IsCalledItsOwnWay() {
        write(
            "vendor/bin/carve",
            "case \"$1\" in *raw-html) echo \"Error: Unknown option: $1\" >&2; exit 2;; esac\ncat >/dev/null\necho \"[$*]\"\n",
        )
        fun flags(safe: Boolean) =
            CarvePhpConverter.toHtml("a", phpPath = "/bin/sh", workingDir = tmp.root.path, safe = safe).getOrThrow().trim()
        assertEquals("[--safe]", flags(safe = true))
        assertEquals("[]", flags(safe = false))
    }

    @Test
    fun theFallbackCallsTheCurrentApi() {
        assumeTrue("PHP not available", runCatching { ProcessBuilder("php", "-v").start().waitFor() }.getOrNull() == 0)
        write(
            "vendor/autoload.php",
            """
            <?php
            namespace MarkupCarve\Carve;
            class Options { public function __construct(public bool ${'$'}rawHtml = false) {} }
            class Carve {
                public static function render(string ${'$'}input, ?Options ${'$'}options = null): string {
                    return ${'$'}input . '|' . var_export(${'$'}options->rawHtml, true);
                }
            }
            """.trimIndent(),
        )
        fun render(safe: Boolean) = CarvePhpConverter.toHtml("a", workingDir = tmp.root.path, safe = safe)
        assertEquals("a|false", render(safe = true).getOrThrow())
        assertEquals("a|true", render(safe = false).getOrThrow())
        write("vendor/autoload.php", "<?php\n")
        assertTrue(render(safe = true).exceptionOrNull()!!.message!!.contains("needs carve-php"))
    }
}
