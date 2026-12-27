package org.markupcarve.carve

import com.intellij.openapi.diagnostic.Logger
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Renders Carve to HTML by shelling out to `markup-carve/carve-php`.
 *
 * Resolution order for the command:
 *   1. an explicit converter script ([scriptPath]) if set and present;
 *   2. the project's `vendor/bin/carve` CLI if installed;
 *   3. an inline one-liner using `Carve::render()` against the project autoloader.
 *
 * The CLI is always told which raw HTML setting applies. carve-php 0.1 refuses that flag and
 * is then called its own way, so it never renders raw HTML unasked. The one-liner sets the
 * `rawHtml` option. A custom script takes no flags and gets `CARVE_SAFE=1` in its environment
 * instead; whether it honors that is up to the script, and the preview's CSP still blocks
 * script execution.
 */
object CarvePhpConverter {

    private val LOG = Logger.getInstance(CarvePhpConverter::class.java)

    private fun inlineScript(safe: Boolean) = """
        require_once 'vendor/autoload.php';
        ${'$'}input = file_get_contents('php://stdin');
        try {
            if (class_exists('\\MarkupCarve\\Carve\\CarveConverter')) {
                ${'$'}converter = new \MarkupCarve\Carve\CarveConverter();
                ${'$'}converter->setSafeMode($safe);
                echo ${'$'}converter->convert(${'$'}input);
                exit(0);
            }
            ${'$'}options = new \MarkupCarve\Carve\Options(rawHtml: ${!safe});
        } catch (\Error ${'$'}e) {
            fwrite(STDERR, 'This project needs carve-php 0.1 or 0.2.1 and newer: ' . ${'$'}e->getMessage());
            exit(3);
        }
        echo \MarkupCarve\Carve\Carve::render(${'$'}input, ${'$'}options);
    """.trimIndent()

    fun toHtml(
        carve: String,
        phpPath: String = "php",
        scriptPath: String = "",
        workingDir: String? = null,
        safe: Boolean = false,
    ): Result<String> {
        return try {
            val effectivePhpPath = phpPath.ifBlank { "php" }
            val vendorCli = workingDir?.let { File(it, "vendor/bin/carve") }

            when {
                scriptPath.isNotBlank() && File(scriptPath).exists() ->
                    run(listOf(effectivePhpPath, scriptPath), carve, workingDir, safe)
                vendorCli != null && vendorCli.exists() -> {
                    val cli = listOf(effectivePhpPath, vendorCli.absolutePath)
                    val flag = if (safe) "--no-raw-html" else "--raw-html"
                    val result = run(cli + flag, carve, workingDir, safe)
                    // The refusal of every 0.1 release.
                    if (result.exceptionOrNull()?.message?.contains("Error: Unknown option: $flag") == true) {
                        run(if (safe) cli + "--safe" else cli, carve, workingDir, safe)
                    } else {
                        result
                    }
                }
                else ->
                    run(listOf(effectivePhpPath, "-r", inlineScript(safe)), carve, workingDir, safe)
            }
        } catch (e: Exception) {
            LOG.warn("carve-php exception", e)
            Result.failure(e)
        }
    }

    private fun run(command: List<String>, carve: String, workingDir: String?, safe: Boolean): Result<String> {
        return try {
            val processBuilder = ProcessBuilder(command).redirectErrorStream(false)
            if (safe) processBuilder.environment()["CARVE_SAFE"] = "1"
            if (workingDir != null) {
                val dir = File(workingDir)
                if (!dir.exists()) {
                    return Result.failure(Exception("Working directory does not exist: $workingDir"))
                }
                processBuilder.directory(dir)
            }

            val process = processBuilder.start()
            // All three pipes move at once: PHP blocks on a full one and would never exit.
            val output = inBackground { process.inputStream.bufferedReader().readText() }
            val errors = inBackground { process.errorStream.bufferedReader().readText() }
            val input = inBackground { process.outputStream.bufferedWriter().use { it.write(carve) } }

            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return Result.failure(Exception("PHP process timed out"))
            }

            val exitCode = process.exitValue()
            if (exitCode != 0) {
                val error = errors.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                LOG.warn("carve-php failed: $error")
                return Result.failure(Exception("PHP exited with code $exitCode: $error"))
            }

            // A renderer that stopped reading rendered only part of the document.
            input.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            Result.success(output.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        } catch (e: Exception) {
            LOG.warn("carve-php exception", e)
            Result.failure(e)
        }
    }

    private const val TIMEOUT_SECONDS = 10L

    private fun <T> inBackground(body: () -> T): FutureTask<T> =
        FutureTask(body).also { thread(isDaemon = true, name = "carve-php-io", block = it::run) }
}
