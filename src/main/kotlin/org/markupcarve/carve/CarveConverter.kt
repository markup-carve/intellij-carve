package org.markupcarve.carve

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.Engine
import org.graalvm.polyglot.PolyglotException
import org.graalvm.polyglot.Source
import org.markupcarve.carve.format.FormatCheck
import org.markupcarve.carve.includes.CarveIncludeExpansion
import org.markupcarve.carve.settings.CarveRenderer
import org.markupcarve.carve.settings.CarveSettings
import java.nio.file.Path

/**
 * Converts Carve markup to an HTML fragment.
 *
 * Two engines, selected in Settings > Tools > Carve:
 *   - [CarveRenderer.CARVE_JS] (default): runs the bundled `carve.iife.js`
 *     (built from `@markup-carve/carve`) on GraalJS - no external dependency.
 *   - [CarveRenderer.CARVE_PHP]: shells out to `markup-carve/carve-php` via CLI.
 */
object CarveConverter {

    private val LOG = Logger.getInstance(CarveConverter::class.java)

    private val standaloneRuntime by lazy { CarveJsRuntime() }
    private val runtime: CarveJsRuntime
        get() {
            val application = ApplicationManager.getApplication() ?: return standaloneRuntime
            return checkNotNull(application.getService(CarveJsRuntime::class.java))
        }

    internal fun sharedEngineForTest(): Engine = runtime.engine

    private val optionsSource by lazy { Source.newBuilder("js", CARVE_OPTIONS_JS, "carve-options.js").build() }
    private val expandSource by lazy { Source.newBuilder("js", CarveIncludeExpansion.EXPAND_JS, "carve-includes.js").build() }
    private val flattenSource by lazy { Source.newBuilder("js", CarveIncludeExpansion.FLATTEN_JS, "carve-flatten.js").build() }
    private val htmlRenderSource by lazy { Source.newBuilder("js", RENDER_HTML_JS, "carve-render.js").build() }
    private val markdownRenderSource by lazy { Source.newBuilder("js", RENDER_MARKDOWN_JS, "carve-render.js").build() }
    private val formatCheckSource by lazy { Source.newBuilder("js", FORMAT_CHECK_JS, "carve-format-check.js").build() }
    private val importOptionsSource by lazy {
        Source.newBuilder("js", "(function (from) { return { from: from }; })", "carve-import-options.js").build()
    }

    private fun newContext(runtime: CarveJsRuntime) = Context.newBuilder("js")
        .engine(runtime.engine)
        .allowAllAccess(false)
        .build()

    /**
     * @param sourceLine when true, carve-js stamps each top-level block with
     *   `data-source-line="{n}"` (1-based). The preview uses those anchors to scroll in
     *   step with the editor. Off by default so HTML export stays clean. The carve-php
     *   renderer has no equivalent option, so scroll sync simply does nothing there -
     *   the preview still renders, it just has no anchors to jump to.
     * @param allowRawHtml when false, `=html` blocks and `{=html}` spans render as escaped
     *   source (carve-js) or through carve-php's `--safe` mode. The preview passes false
     *   unless the user allowed raw HTML in a trusted project; export keeps the default.
     */
    fun toHtml(
        carve: String,
        project: Project? = null,
        sourceLine: Boolean = false,
        allowRawHtml: Boolean = true,
    ): String {
        if (project != null && CarveSettings.getInstance(project).renderer == CarveRenderer.CARVE_PHP) {
            val settings = CarveSettings.getInstance(project)
            val result = CarvePhpConverter.toHtml(
                carve = carve,
                phpPath = settings.phpPath,
                scriptPath = settings.phpCarveScript,
                workingDir = project.basePath,
                safe = !allowRawHtml,
            )
            if (result.isSuccess) {
                return result.getOrThrow()
            }
            val error = result.exceptionOrNull()?.message ?: "Unknown error"
            return errorHtml("Carve PHP error", error)
        }

        return renderWithJs(carve, htmlRenderSource, sourceLine, allowRawHtml)
    }

    /**
     * Render to Markdown.
     *
     * There is no PHP branch here on purpose: the renderer setting names which
     * engine produces the PREVIEW, and the Markdown target is only reachable
     * through the bundled JS build. A `CarveRenderer.CARVE_PHP` project still
     * exports Markdown, from the bundle, rather than failing.
     */
    fun toMarkdown(carve: String): String = renderWithJs(carve, markdownRenderSource)

    /**
     * Render to HTML with `{{ path }}` includes expanded (spec PART 9 section 19).
     *
     * [root] is the containment root [org.markupcarve.carve.includes.CarveIncludeRoot]
     * derived, and [documentId] the canonical path of the document being
     * previewed. Both are the host's to supply; the engine performs no file I/O.
     *
     * Returns null when the bundle is unavailable or the expansion throws, so a
     * caller falls back to the plain render rather than showing an error page
     * for a document that renders perfectly well without its includes.
     */
    fun toHtmlWithIncludes(
        carve: String,
        root: Path,
        documentId: String,
        sourceLine: Boolean = false,
        allowRawHtml: Boolean = true,
    ): CarveIncludeExpansion.Result? {
        return try {
            val runtime = runtime
            val bundleSource = runtime.bundleSource ?: return null
            newContext(runtime)
                .use { context ->
                    context.eval(bundleSource)
                    val optionsBuilder = context.eval(
                        optionsSource,
                    )
                    val expand = context.eval(
                        expandSource,
                    )
                    CarveIncludeExpansion.read(
                        expand.execute(
                            carve,
                            optionsBuilder.execute(sourceLine, allowRawHtml),
                            CarveIncludeExpansion.resolver(root),
                            documentId,
                        ),
                    )
                }
        } catch (e: Exception) {
            LOG.warn("Carve include expansion failed", e)
            null
        }
    }

    /**
     * Write the document back as ONE self-contained Carve file, every include
     * expanded in place - the `carve flatten` shape.
     *
     * A plain Carve export must NOT do this. Spec I15 says writing a document
     * back as Carve returns the author's document, directives and all, which is
     * why this is a separate named action rather than an option on one.
     */
    fun toFlattenedCarve(
        carve: String,
        root: Path,
        documentId: String,
    ): CarveIncludeExpansion.Flattened? {
        return try {
            val runtime = runtime
            val bundleSource = runtime.bundleSource ?: return null
            newContext(runtime)
                .use { context ->
                    context.eval(bundleSource)
                    val flatten = context.eval(
                        flattenSource,
                    )
                    CarveIncludeExpansion.readFlattened(
                        flatten.execute(carve, CarveIncludeExpansion.resolver(root), documentId),
                    )
                }
        } catch (e: Exception) {
            LOG.warn("Carve flatten failed", e)
            null
        }
    }

    /**
     * Convert Markdown or HTML to Carve with the bundled engine's importers.
     *
     * Fails instead of returning an error page, so a broken conversion never
     * lands in a `.crv` file.
     */
    fun importToCarve(source: String, format: CarveImportFormat): Result<String> {
        return try {
            val runtime = runtime
            val bundleSource = runtime.bundleSource
                ?: return Result.failure(IllegalStateException("Bundled carve.iife.js is missing from the plugin."))
            newContext(runtime)
                .use { context ->
                    context.eval(bundleSource)
                    val engine = context.getBindings("js").getMember("carve")
                    val importers = engine?.getMember("importers")
                        ?: return Result.failure(IllegalStateException("'carve.importers' not found in bundle."))
                    val options = context.eval(importOptionsSource).execute(format.from)
                    // importDocument writes canonical Carve source already.
                    val result = importers.getMember("importDocument").execute(source, options)
                    Result.success(result.getMember("source").asString())
                }
        } catch (e: Exception) {
            LOG.warn("Carve import (${format.from}) failed", e)
            Result.failure(e)
        }
    }

    /** Runs [body] with a check backed by one engine context. Fails when the engine does. */
    fun <T> withFormatCheck(body: (FormatCheck) -> T): Result<T> = try {
        val runtime = runtime
        val bundleSource = checkNotNull(runtime.bundleSource) { "Bundled carve.iife.js is missing from the plugin." }
        newContext(runtime).use { context ->
            context.eval(bundleSource)
            val functions = context.eval(formatCheckSource)
            fun ask(name: String, vararg arguments: Any) = functions.getMember(name).execute(*arguments).asBoolean()
            Result.success(
                body(object : FormatCheck {
                    override fun onlyChanges(before: String, after: String, node: String) =
                        ask("onlyChanges", before, after, node)

                    override fun isInline(source: String, start: Int, end: Int) =
                        ask("isInline", source, utf8(source, start), utf8(source, end))

                    override fun isCode(source: String, start: Int, end: Int) =
                        ask("isCode", source, utf8(source, start), utf8(source, end))
                }),
            )
        }
    } catch (e: PolyglotException) {
        LOG.warn("Carve format check failed", e)
        Result.failure(e)
    } catch (e: IllegalStateException) {
        LOG.warn("Carve format check failed", e)
        Result.failure(e)
    }

    /** The engine counts positions in UTF-8 bytes. */
    private fun utf8(source: String, index: Int): Int = source.substring(0, index).toByteArray().size

    private fun renderWithJs(
        carve: String,
        renderSource: Source,
        sourceLine: Boolean = false,
        allowRawHtml: Boolean = true,
    ): String {
        return try {
            val runtime = runtime
            val bundleSource = runtime.bundleSource
                ?: return errorHtml("Carve renderer unavailable", "Bundled carve.iife.js is missing from the plugin.")
            newContext(runtime)
                .use { context ->
                    context.eval(bundleSource)
                    context.getBindings("js").getMember("carve")
                        ?: return errorHtml("Carve renderer error", "Global 'carve' not found in bundle.")
                    val optionsBuilder = context.eval(
                        optionsSource,
                    )
                    val options = optionsBuilder.execute(sourceLine, allowRawHtml)
                    val render = context.eval(renderSource)
                    render.execute(carve, options).asString()
                }
        } catch (e: Exception) {
            LOG.warn("Carve JS render failed", e)
            errorHtml("Carve render error", e.message ?: e.toString())
        }
    }

    /** `(source, options) -> html`: parse with the extension set, decorate links, render. */
    private val RENDER_HTML_JS = """
        (function (source, options) {
          var tree = carve.parse(source, { extensions: options.extensions });
          return carve.renderPreview(carve.decorateLinks(tree), options);
        })
    """.trimIndent()

    /** `(source) -> markdown`: the engine's own Markdown export, with no extension set. */
    private val RENDER_MARKDOWN_JS = """
        (function (source) {
          return carve.exporters.toMarkdown(carve.parse(source)).output;
        })
    """.trimIndent()

    /**
     * Returns the render options: the standard Carve 0.2 extensions an embedded
     * preview can draw zero-config (from `carve.extensions`, tabs from the root),
     * scroll anchors and the raw-HTML switch. Heading permalinks and the
     * `heading-ref` class on `[Heading][]` links are document transforms (C2-X-053).
     *
     * Bare URLs and off-site links are decorated by `carve.decorateLinks`.
     * `citations`, `glossary` and `index` resolve through document transforms,
     * which `carve.renderPreview` runs. Each factory is called fresh per render.
     */
    private val CARVE_OPTIONS_JS = """
        (function (sourceLine, allowRawHtml) {
          var e = carve.extensions;
          var set = e.withExtensions(
            e.details(), e.mermaid(), e.mathBlock(), e.spoiler(), e.chart(), e.codeGroup(), e.listTable(),
            e.citations(), e.glossary(), e.index(), e.imgFence(),
            e.tabs(), e.headingPermalinks(), e.headingReference()
          );
          return {
            extensions: set.extensions,
            renderers: set.renderers,
            transforms: set.transforms || [],
            sourceLines: !!sourceLine,
            rawHtml: allowRawHtml !== false
          };
        })
    """.trimIndent()

    /** The destination a link trial uses, so that the links already in the document still count. */
    const val NEW_LINK = "carve-format-link"

    /** The [FormatCheck] functions. `onlyChanges` ignores positions. */
    private val FORMAT_CHECK_JS = """
        (function () {
          function onlyChanges(before, after, type) {
            function tree(source) { return carve.decorateLinks(carve.parse(source)); }
            function read(tree, unwrap) {
              var links = 0, nested = false;
              function items(list) {
                var out = [];
                function push(item) {
                  var last = out[out.length - 1];
                  if (item && last && item.type === "text" && last.type === "text") last.value += item.value;
                  else out.push(item);
                }
                list.forEach(function (item) {
                  var match = item && item.type === type && (type !== "link" || item.href === "$NEW_LINK");
                  if (!unwrap || !match) return push(plain(item));
                  if (type === "link" && links++) nested = true;
                  items(item.children || [{ type: "text", value: item.value }]).forEach(push);
                  if (type === "link") links--;
                });
                return out;
              }
              function plain(value) {
                if (Array.isArray(value)) return items(value);
                if (!value || typeof value !== "object") return value;
                var copy = {}, link = value.type === "link";
                if (link && links++) nested = true;
                Object.keys(value).sort().forEach(function (key) {
                  if (key !== "pos" && key !== "srcByteLength") copy[key] = plain(value[key]);
                });
                if (link) links--;
                return copy;
              }
              var text = JSON.stringify(plain(tree));
              return nested ? null : text;
            }
            before = tree(before);
            after = tree(after);
            var content = read(after, true);
            return content !== null && content === read(before, true) && read(after, false) !== read(before, false);
          }

          var PLAIN = ["text", "non_breaking_space", "soft_break", "hard_break", "smart_punctuation"];
          var INLINE_PARENTS = ["paragraph", "heading", "cell_paragraph", "definition_term", "line", "caption", "snippet_definition", "citation_definition", "leaf_extension"];
          function holds(node, start, end) { return node.pos && node.pos.startOffset <= start && node.pos.endOffset >= end; }
          function find(node, test) {
            return test(node) || (node.children || []).some(function (child) { return find(child, test); });
          }
          /** Whether the range covers whole nodes of one inline run, or parts of its plain text. */
          function covers(list, start, end) {
            if (!list.length || !list.every(function (node) { return node.pos; })) return false;
            if (list[0].pos.startOffset > start || list[list.length - 1].pos.endOffset < end) return false;
            return list.every(function (node) {
              var from = node.pos.startOffset, to = node.pos.endOffset;
              if (PLAIN.indexOf(node.type) >= 0 || to <= start || from >= end || (from >= start && to <= end)) return true;
              return covers(node.children || [], start, end);
            });
          }
          function utf8(text) { return unescape(encodeURIComponent(text)); }
          /** The bare URLs in a text node, as [from, to] pairs in its source. */
          function urls(node, raw) {
            var spans = [], at = 0, match, pattern = /mailto:\S*/gi;
            if (utf8(node.value) !== raw) {
              // An escape shifts the offsets, so every character up to the next blank counts.
              pattern = /(?:https?:\/\/|mailto:)\S*/gi;
            } else {
              var parent = { type: "paragraph", children: [{ type: "text", value: node.value }] };
              carve.decorateLinks({ type: "document", children: [parent] }).children[0].children.forEach(function (part) {
                var length = utf8(part.type === "link" ? part.children[0].value : part.value).length;
                if (part.type === "link") spans.push([at, at + length]);
                at += length;
              });
            }
            while ((match = pattern.exec(raw))) spans.push([match.index, match.index + match[0].length]);
            return spans;
          }
          function cutsUrl(document, source, start, end) {
            var bytes = utf8(source);
            return find(document, function (node) {
              if (node.type !== "text" || !node.pos) return false;
              var offset = node.pos.startOffset;
              return urls(node, bytes.slice(offset, node.pos.endOffset)).some(function (span) {
                var from = offset + span[0], to = offset + span[1];
                return from < end && to > start && (from < start || to > end);
              });
            });
          }
          return {
            onlyChanges: onlyChanges,
            isInline: function (source, start, end) {
              var document = carve.parse(source);
              return find(document, function (node) {
                return INLINE_PARENTS.indexOf(node.type) >= 0 && holds(node, start, end) && covers(node.children || [], start, end);
              }) && !cutsUrl(document, source, start, end);
            },
            isCode: function (source, start, end) {
              return find(carve.parse(source), function (node) {
                return node.type === "code" && node.pos.startOffset === start && node.pos.endOffset === end;
              });
            }
          };
        })()
    """.trimIndent()

    private fun errorHtml(title: String, message: String): String {
        val safe = message
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return """<div style="color:#dc3545;background:#f8d7da;padding:10px;border-radius:5px;">
            |<strong>$title:</strong> $safe
            |</div>""".trimMargin()
    }
}
