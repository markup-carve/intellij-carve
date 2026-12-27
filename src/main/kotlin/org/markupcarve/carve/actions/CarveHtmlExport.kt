package org.markupcarve.carve.actions

import org.markupcarve.carve.preview.CarveCodeHighlight
import org.markupcarve.carve.preview.CarvePreviewAssets
import org.markupcarve.carve.preview.CarveTaskCheckboxStyles

/**
 * The standalone page written by [ExportHtmlAction].
 *
 * highlight.js, the Carve grammar and the light theme are inlined rather than
 * linked: the file has to work wherever it is copied, and the plugin's asset
 * extraction directory is neither portable nor stable across plugin updates.
 */
object CarveHtmlExport {

    fun page(title: String, content: String): String {
        return """<!DOCTYPE html>
<html lang="en" data-theme="light">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>$title</title>
    <style>
${inlineStyle(CarvePreviewAssets.readText(CarvePreviewAssets.HIGHLIGHT_LIGHT_CSS))}
    </style>
    <style>
${inlineStyle(CarvePreviewAssets.readText(CarvePreviewAssets.HIGHLIGHT_TABLE_CSS))}
    </style>
    <style>
${inlineStyle(CarvePreviewAssets.readText(CarvePreviewAssets.HIGHLIGHT_CARVE_CSS))}
    </style>
    <style>
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
            line-height: 1.6;
            max-width: 820px;
            margin: 0 auto;
            padding: 20px;
            color: #333;
        }
        h1 { border-bottom: 2px solid #3498db; padding-bottom: 10px; }
        h2 { border-bottom: 1px solid #ddd; padding-bottom: 5px; }
        code { background: #f4f4f4; padding: 2px 6px; border-radius: 3px;
            font-family: 'JetBrains Mono', Consolas, monospace; }
        pre { background: #f4f4f4; padding: 15px; border-radius: 5px; overflow-x: auto; }
        pre code, pre code.hljs { background: none; padding: 0; }
        blockquote {
            border-inline-start: 3px solid color-mix(in srgb, currentColor 50%, transparent);
            margin: 1rem 0;
            padding-block: .25rem;
            padding-inline-start: 1rem;
            color: inherit;
        }
        blockquote > p { margin-block: 0 .75rem; }
        blockquote > :first-child { margin-block-start: 0; }
        blockquote > :last-child { margin-block-end: 0; }
        figure:has(> blockquote) { text-align: start; }
        figure > blockquote { margin-block-end: 0; }
        figure:has(> blockquote) > figcaption { padding-inline-start: calc(1rem + 3px); }
        @media (forced-colors: active) { blockquote { border-color: CanvasText; } }
        table { border-collapse: collapse; width: 100%; margin: 1em 0; }
        th, td { border: 1px solid #ddd; padding: 8px 12px; text-align: left; }
        th { background: #f8f9fa; }
        table caption { caption-side: bottom; font-size: 0.9em; color: #666; padding-top: 0.5em; }
        mark { background: #fff3cd; }
        del { color: #dc3545; }
        ins { color: #28a745; text-decoration: none; border-bottom: 1px solid #28a745; }
        img { max-width: 100%; height: auto; }
        figure { margin: 1em 0; text-align: center; }
        figcaption { font-size: 0.9em; color: #666; margin-top: 0.5em; }
        dt { font-weight: bold; margin-top: 0.75em; }
        dd { margin: 0 0 0 2em; }
        abbr[title] { text-decoration: underline dotted; cursor: help; }
        .mention, .tag { display: inline-block; padding: 0 4px; border-radius: 4px; font-size: 0.95em; }
        .mention { background: #e7f0fb; color: #1c5fb4; }
        .tag { background: #eef3e7; color: #4a7a18; }
        [role="doc-endnotes"] { margin-top: 2em; font-size: 0.9em; color: #555; }
        [role="doc-noteref"], [role="doc-backlink"] { text-decoration: none; }
        [role="doc-backlink"] { margin-left: 0.4em; }
        .admonition { margin: 1em 0; padding: 0.75em 1em; border-left: 4px solid #3498db;
            border-radius: 4px; background: #f4f8fd; }
        .admonition > :first-child { margin-top: 0; }
        .admonition > :last-child { margin-bottom: 0; }
        .admonition-title { font-weight: 700; margin: 0 0 0.4em; }
        .admonition.tip, .admonition.success { border-color: #2ecc71; background: #f2fbf5; }
        .admonition.warning { border-color: #f39c12; background: #fef8ee; }
        .admonition.danger { border-color: #e74c3c; background: #fdf3f2; }
        .admonition.example { border-color: #9b59b6; background: #f9f4fb; }
        .admonition.quote { border-color: #95a5a6; background: #f7f9f9; }
        div.chart { max-width: 560px; margin: 1em 0; }
        .math.display { display: block; text-align: center; margin: 1em 0; }
        .featured { background: linear-gradient(90deg, #eaf4ff, transparent);
            border-left: 4px solid #3498db; padding: 0.3em 0.6em; border-radius: 4px; }
        .error { color: #c0392b; font-weight: 600; }
        .success { color: #27ae60; font-weight: 600; }
        .warn { color: #b9770e; font-weight: 600; }
        li:has(> .error), li:has(> input + .error) { background: #fdf3f2; border-radius: 4px; }
        li:has(> .success), li:has(> input + .success) { background: #f2fbf5; border-radius: 4px; }
${CarveCodeHighlight.DIFF_CSS}
${CarveTaskCheckboxStyles.CSS}
    </style>
    <script>
        window.MathJax = {
            tex: { inlineMath: [['\\(', '\\)']], displayMath: [['\\[', '\\]']] },
            options: { skipHtmlTags: ['script', 'noscript', 'style', 'textarea', 'pre', 'code'] }
        };
    </script>
    <script async src="https://cdn.jsdelivr.net/npm/mathjax@3/es5/tex-mml-chtml.js"></script>
</head>
<body>
    $content
    <script>
${inlineScript(CarvePreviewAssets.readText(CarvePreviewAssets.HIGHLIGHT_JS))}
    </script>
    <script>
${inlineScript(CarvePreviewAssets.readText(CarvePreviewAssets.HIGHLIGHT_CARVE_JS))}
    </script>
    <script>
${CarveCodeHighlight.SCRIPT}
        carveHighlightCode(document);
    </script>${chartScripts(content)}
</body>
</html>
"""
    }

    /**
     * Chart.js is 200 KB, so only a page that may have a chart carries it. The check is loose on
     * purpose: raw HTML spells the element in many ways, and a missed chart is invisible.
     */
    private fun chartScripts(content: String): String {
        if (!content.contains("application/json", ignoreCase = true) || "chart" !in content) return ""
        return """
    <script>
/*
${CarvePreviewAssets.readText(CHART_LICENSE)}
*/
${inlineScript(CarvePreviewAssets.readText(CarvePreviewAssets.CHART_JS))}
    </script>
    <script>
$CHART_SCRIPT
    </script>"""
    }

    /** The exported file is a copy of Chart.js, and its license wants the notice in every copy. */
    private const val CHART_LICENSE = "chart/LICENSE.md"

    /** Unanimated, so that a PDF print does not catch a half-drawn chart. A config that fails shows its source. */
    internal val CHART_SCRIPT = """
        Chart.defaults.animation = false;
        document.querySelectorAll('div.chart').forEach(function (el) {
            // A `::: chart` container has the same class and holds whole charts.
            var script = el.querySelector(':scope > script[type="application/json"]');
            if (!script) return;
            var canvas = document.createElement('canvas');
            // Chart.js sizes a chart by its parent, so text beside the canvas would make it grow without end.
            var box = document.createElement('div');
            box.appendChild(canvas);
            script.replaceWith(box);
            try {
                var config = JSON.parse(script.textContent);
                // Chart.js takes these without an error and draws nothing.
                if (Object(config) !== config || Array.isArray(config)) throw new TypeError('not a chart config');
                new Chart(canvas, config);
            } catch (e) {
                var source = document.createElement('pre');
                source.textContent = script.textContent;
                box.replaceWith(source);
            }
        });
    """.trimIndent()

    /** An end tag inside the payload would close the element early. */
    fun inlineScript(js: String): String = js.replace(Regex("</(script)", RegexOption.IGNORE_CASE), "<\\\\/$1")

    fun inlineStyle(css: String): String = css.replace(Regex("</(style)", RegexOption.IGNORE_CASE), "<\\\\/$1")
}
