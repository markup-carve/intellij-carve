package org.markupcarve.carve.corpus

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The grammar declarations in `build.gradle.kts` are claims about the CONSTRUCT, and this
 * is what measures them.
 *
 * `checkGrammarDeclarations` can only ask whether a rule of the same NAME still exists on
 * the other side. That is blind to the one error `pluginOnlyGrammarRules` is most likely
 * to accumulate - upstream highlighting the construct under a different rule name - because
 * a factoring difference is exactly where the names diverge (markup-carve/intellij-carve#135,
 * and markup-carve/vscode-carve#200 from the other side). Four declarations were false for
 * a while for that reason, and the fifth, `cross-reference`, was false when this check
 * first ran: vscode-carve highlights `</#id>` inside its `autolink` rule.
 *
 * So each declaration names a fixture, and the claim is measured over that fixture with
 * BOTH grammars driven through the same engine:
 *
 *   plugin-only      - upstream highlights NOTHING the local rule owns.
 *   grouped upstream - upstream highlights EVERYTHING the local rule owns, elsewhere.
 *   covered locally  - this grammar highlights everything the UPSTREAM rule owns.
 *
 * The three differ only in which grammar owns the rule and which way the assertion points,
 * which is why they are one helper used three times.
 *
 * The upstream half needs `build/grammar-drift/upstream.tmLanguage.json`, which
 * `fetchUpstreamGrammar` writes; run `./gradlew checkGrammarConstructs`. Without it those
 * arms are SKIPPED rather than passed - a declarations check that reports "still true"
 * because it could not reach the network is worse than none.
 */
class CarveGrammarDeclarationTest {

    @Test
    fun everyLocalDeclarationNamesAFixtureThatExercisesItsRule() {
        val declared = pluginOnly + groupedUpstream
        assertTrue("no local grammar declarations to check", declared.isNotEmpty())
        for ((rule, fixture) in declared) {
            val spans = ownedSpans(localGrammar, rule, fixtureText(rule, fixture))
            assertTrue(
                "$rule is declared against $fixture, but the local rule owns nothing in it. " +
                    "The fixture must contain the construct, not merely some text another rule scopes.",
                spans.isNotEmpty(),
            )
        }
    }

    @Test
    fun aPluginOnlyConstructIsHighlightedByNothingUpstream() {
        val upstream = requireUpstream()
        val upstreamGrammar = CarveTextMateTokenizer.grammarFrom(upstream)
        for ((rule, fixture) in pluginOnly) {
            val text = fixtureText(rule, fixture)
            for (span in ownedSpans(localGrammar, rule, text)) {
                assertTrue(
                    "$rule is declared plugin-only, but vscode-carve highlights ${span.text.trim()} " +
                        "in $fixture. It is not a construct upstream lacks - find the upstream rule " +
                        "that scopes it and move the entry to localRulesGroupedUpstream.",
                    !upstreamGrammar.highlightsAnythingIn(text, span),
                )
            }
        }
    }

    @Test
    fun aGroupedConstructIsHighlightedUpstreamUnderAnotherRule() {
        val upstream = requireUpstream()
        assertTrue("no grouped declarations to check", groupedUpstream.isNotEmpty())
        val upstreamGrammar = CarveTextMateTokenizer.grammarFrom(upstream)
        for ((rule, fixture) in groupedUpstream) {
            if (rule in unmeasurableUpstream) continue
            val text = fixtureText(rule, fixture)
            for (span in ownedSpans(localGrammar, rule, text)) {
                assertTrue(
                    "$rule is declared as grouped into an upstream rule, but vscode-carve leaves " +
                        "${span.text.trim()} in $fixture unhighlighted. That is a construct upstream " +
                        "does not have, which is pluginOnlyGrammarRules, not a grouping delta.",
                    upstreamGrammar.highlightsAnythingIn(text, span),
                )
            }
        }
    }

    @Test
    fun anUnmeasurableExemptionStillDescribesUpstream() {
        val upstream = JsonParser.parseString(requireUpstream().readText())
        for ((rule, upstreamRules) in unmeasurableUpstream) {
            assertTrue(
                "$rule is exempt from the grouped check but is not a grouped declaration",
                groupedUpstream.any { it.first == rule },
            )
            for (upstreamRule in upstreamRules) {
                val reached = includesOf(upstream, "#$upstreamRule", insideCapture = false)
                assertTrue(
                    "$rule is exempt because vscode-carve reaches #$upstreamRule only from captures, " +
                        "but vscode-carve no longer includes #$upstreamRule - drop it from groupedUnmeasurableUpstream",
                    reached.isNotEmpty(),
                )
                assertTrue(
                    "vscode-carve now includes #$upstreamRule outside a capture, so this engine can measure " +
                        "$rule again - drop it from groupedUnmeasurableUpstream",
                    reached.all { it },
                )
            }
        }
    }

    @Test
    fun anUpstreamConstructDeclaredCoveredIsHighlightedLocally() {
        val upstream = requireUpstream()
        assertTrue("no covered-locally declarations to check", coveredLocally.isNotEmpty())
        val local = CarveTextMateTokenizer.grammarFrom(localGrammar)
        for ((rule, localAndFixture) in coveredLocally) {
            val localRule = localAndFixture.substringBefore('@')
            val fixture = localAndFixture.substringAfter('@')
            val text = fixtureText(rule, fixture)
            val localSpans = ownedSpans(localGrammar, localRule, text)
            val spans = ownedSpans(upstream, rule, text)
            assertTrue(
                "$rule has no overlap with local '$localRule' in $fixture",
                spans.any { span -> localSpans.any { it.start < span.end && it.end > span.start } },
            )
            assertTrue(
                "$rule is declared covered by a local rule, but the upstream rule owns nothing in " +
                    "$fixture - so the fixture does not contain the construct being declared away.",
                spans.isNotEmpty(),
            )
            for (span in spans) {
                assertTrue(
                    "$rule is declared as already covered locally, but this grammar leaves " +
                        "${span.text.trim()} in $fixture unhighlighted. The declaration is silencing " +
                        "a real gap - port the rule instead.",
                    local.highlightsAnythingIn(text, span),
                )
            }
        }
    }

    /**
     * Upstream rules the IDE's engine cannot run own nothing here, so the span-by-span check
     * above has nothing to compare. Both halves are measured instead: the upstream rule still
     * owns nothing in the fixture (once it fires, the entry belongs in the covered map), and
     * the named local rule owns the construct there.
     */
    @Test
    fun anUnrunnableUpstreamRuleIsStillUnrunnableAndItsConstructIsHighlightedLocally() {
        val upstream = requireUpstream()
        assertTrue("no unrunnable-upstream declarations to check", unrunnableUpstream.isNotEmpty())
        for ((rule, localAndFixture) in unrunnableUpstream) {
            val localRule = localAndFixture.substringBefore('@')
            val fixture = localAndFixture.substringAfter('@')
            val text = fixtureText(rule, fixture)
            val upstreamSpans = ownedSpans(upstream, rule, text)
            assertTrue(
                "$rule is declared unrunnable in the IDE's engine, but it owns " +
                    "${upstreamSpans.joinToString { it.text.trim() }} in $fixture. Move it to " +
                    "upstreamRulesCoveredLocally, where each of those spans is measured.",
                upstreamSpans.isEmpty(),
            )
            assertTrue(
                "$rule is declared highlighted by local '$localRule', which owns nothing in $fixture",
                ownedSpans(localGrammar, localRule, text).any { span ->
                    span.start in constructRange(rule, text)
                },
            )
        }
    }

    private fun constructRange(rule: String, text: String): IntRange {
        if (rule == "caption") {
            val caption = text.indexOf("\n^ ")
            require(caption > 0 && text.startsWith("|"))
            return caption + 1 until text.length
        }
        if (rule == "fence-attributes-rest") {
            val opener = text.substringBefore('\n')
            require(opener.startsWith("```") && opener.contains(" {") && opener.endsWith("}"))
            return opener.indexOf('{') until opener.length
        }
        if (rule == "code-block-behind-a-container-prefix") {
            val item = text.lastIndexOf("\n- item\n\n  ```")
            require(item >= 0)
            val fence = text.indexOf("  ```", item)
            return fence until text.length
        }
        if (rule == "description-list-in-quoted-item") {
            require(text.startsWith("> - :: "))
            return 4 until 6
        }
        if (rule == "glued-attributes") {
            require(text.startsWith("# ") && "*{" in text.substringBefore('\n'))
            return text.indexOf("*{") + 1 until text.indexOf('}')
        }
        if (rule == "task-state") {
            require(text.startsWith("- [ ] "))
            return 2 until 5
        }
        val opener = text.substringBefore('\n')
        val delimiter = opener.takeWhile { it == ':' }
        val width = if (rule.endsWith("-long-colon-container")) 6 else rule.substringAfterLast('-').toInt()
        require(delimiter.length == width && opener.startsWith("$delimiter "))
        val end = text.trimEnd().lastIndexOf("\n$delimiter")
        require(end > opener.length && text.trimEnd().endsWith("\n$delimiter"))
        return opener.length + 1 until end
    }

    companion object {
        private const val PLUGIN_ONLY = "carve.declarations.pluginOnly"
        private const val GROUPED = "carve.declarations.groupedUpstream"
        private const val COVERED = "carve.declarations.coveredLocally"
        private const val UNMEASURABLE = "carve.declarations.unmeasurableUpstream"
        private const val UNRUNNABLE = "carve.declarations.unrunnableUpstream"

        private val repoRoot: File by lazy {
            var dir: File? = File(System.getProperty("user.dir")).absoluteFile
            while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
            dir ?: File(System.getProperty("user.dir"))
        }

        private val localGrammar: File by lazy {
            File(repoRoot, "src/main/resources/textmate/carve.tmLanguage.json")
        }

        private val fixturesDir: File by lazy { File(repoRoot, "src/test/resources/fixtures") }

        private fun rawProperty(key: String): String =
            System.getProperty(key)
                ?: error("$key was not set. Run the tests through Gradle: build.gradle.kts owns the declarations.")

        /** `rule=fixture.crv;rule=fixture.crv`, the one encoding a system property can carry. */
        private fun declarations(key: String): List<Pair<String, String>> =
            rawProperty(key)
                .split(';')
                .filter { it.isNotBlank() }
                .map { it.substringBefore('=') to it.substringAfter('=') }

        private val pluginOnly: List<Pair<String, String>> by lazy { declarations(PLUGIN_ONLY) }
        private val groupedUpstream: List<Pair<String, String>> by lazy { declarations(GROUPED) }
        private val coveredLocally: List<Pair<String, String>> by lazy { declarations(COVERED) }
        private val unrunnableUpstream: List<Pair<String, String>> by lazy { declarations(UNRUNNABLE) }
        private val unmeasurableUpstream: Map<String, List<String>> by lazy {
            declarations(UNMEASURABLE).associate { (rule, rules) -> rule to rules.split(',').filter { it.isNotBlank() } }
        }
        private val CAPTURE_KEYS = setOf("captures", "beginCaptures", "endCaptures", "whileCaptures")

        /** One entry per include of [target] in [node]: whether it sits inside a capture. */
        private fun includesOf(node: JsonElement, target: String, insideCapture: Boolean): List<Boolean> = when {
            node.isJsonArray -> node.asJsonArray.flatMap { includesOf(it, target, insideCapture) }
            node.isJsonObject -> node.asJsonObject.entrySet().flatMap { (key, value) ->
                when {
                    key == "include" && value.isJsonPrimitive && value.asString == target -> listOf(insideCapture)
                    else -> includesOf(value, target, insideCapture || key in CAPTURE_KEYS)
                }
            }
            else -> emptyList()
        }

        private fun fixtureText(rule: String, fixture: String): String {
            val file = File(fixturesDir, fixture)
            assertTrue("$rule names a fixture that does not exist: ${file.path}", file.isFile)
            return file.readText()
        }

        /**
         * The non-blank ranges [rule] owns in [text]. Blank ones are dropped because a
         * newline inside a block is text no grammar needs a rule for, and requiring the
         * other side to scope it would fail every block-level declaration.
         */
        private fun ownedSpans(grammar: File, rule: String, text: String): List<CarveTextMateTokenizer.Span> =
            CarveTextMateTokenizer.grammarProbing(grammar, rule)
                .probedSpans(text)
                .filter { it.text.isNotBlank() }

        /** The upstream grammar, or a skip - never a silent pass. */
        private fun requireUpstream(): File {
            val path = System.getProperty("carve.upstreamGrammar")
            val file = path?.let { File(it) }
            assumeTrue(
                "vscode-carve's grammar has not been fetched, so the declarations were NOT measured " +
                    "against upstream. Run ./gradlew checkGrammarConstructs.",
                file != null && file.isFile && file.length() > 0,
            )
            return file!!
        }
    }
}
