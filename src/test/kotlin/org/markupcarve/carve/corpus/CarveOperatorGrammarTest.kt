package org.markupcarve.carve.corpus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarveOperatorGrammarTest {
    @Test
    fun completeRunsHaveTypographyScope() {
        val arrows = listOf(
            "-->", "<--", "<-->", "--->", "<---", "<--->",
            "==>", "<==", "<==>", "===>", "<===", "<===>",
        )
        val signs = listOf("!=", "<=", ">=", "-<=", ">=-")
        for (run in arrows + signs) {
            val snapshot = CarveTextMateTokenizer.snapshot("a $run b\n")
            assertTrue("$run should have typography scope: $snapshot", snapshot.contains("typography.carve"))
        }
    }

    @Test
    fun arrowBeforeBracedHighlightCloserIsTypography() {
        val snapshot = CarveTextMateTokenizer.snapshot("{=a -->=}\n")
        assertTrue("braced highlight arrow: $snapshot", snapshot.contains("--> -> source.carve markup.changed.carve constant.character.entity.typography.carve"))
    }

    @Test
    fun longArrowBeforeLiteralBraceStaysTypography() {
        val snapshot = CarveTextMateTokenizer.snapshot("a <---} b\n")
        assertTrue("long arrow must keep typography scope: $snapshot", snapshot.contains("<--- -> source.carve constant.character.entity.typography.carve"))
    }

    @Test
    fun arrowBeforeDeletionCloserLeavesCloserAvailable() {
        val snapshot = CarveTextMateTokenizer.snapshot("{-<---} and plain\n")
        assertTrue("deletion must close: $snapshot", snapshot.contains("-} -> source.carve markup.deleted.critic.carve keyword.control.critic.carve"))
        assertTrue("following text must be plain: $snapshot", snapshot.contains(" and plain") && !snapshot.contains(" and plain -> source.carve markup.deleted"))
    }

    @Test
    fun comparisonAndDashBeforeBracedCloserKeepTypography() {
        for (input in listOf("{-a <=---} tail\n", "{=a <=--=} tail\n")) {
            val snapshot = CarveTextMateTokenizer.snapshot(input)
            assertTrue("comparison must be scoped: $snapshot", snapshot.contains("<= -> source.carve"))
            assertTrue("dash must be scoped: $snapshot", Regex("(?m)^-- -> .*constant\\.character\\.entity\\.typography\\.carve$").containsMatchIn(snapshot))
            assertTrue("span must close: $snapshot", snapshot.contains(" tail") && !snapshot.contains(" tail -> source.carve markup"))
        }
    }

    @Test
    fun dashRunsBeforeHighlightCloserKeepTypography() {
        for ((source, run) in listOf(
            "{=x--=}\n" to "--", "{=x---=}\n" to "---", "{=x----=}\n" to "----",
        )) {
            val snapshot = CarveTextMateTokenizer.snapshot(source)
            assertTrue("dash before highlight closer must be scoped: $snapshot",
                Regex("(?m)^$run -> .*constant\\.character\\.entity\\.typography\\.carve$").containsMatchIn(snapshot))
            assertTrue("highlight must close: $snapshot", snapshot.contains("=}"))
        }
    }

    @Test
    fun longDashBeforeDeletionCloserKeepsFollowingTextPlain() {
        for (input in listOf("{-a ----} tail\n", "{-a -----} tail\n")) {
            val snapshot = CarveTextMateTokenizer.snapshot(input)
            assertTrue("deletion must close: $snapshot", snapshot.contains("-} -> source.carve markup.deleted.critic.carve keyword.control.critic.carve"))
            assertTrue("following text must be plain: $snapshot", snapshot.contains(" tail") && !snapshot.contains(" tail -> source.carve markup.deleted"))
        }
    }

    @Test
    fun loneOperatorCharactersLeaveDashRunsToTypography() {
        for ((source, run) in listOf(
            "a >-- b\n" to "--", "a=-- b\n" to "--",
            "a !-- b\n" to "--", "a >--- b\n" to "---",
            "a >---- b\n" to "----", "a <---- b\n" to "----",
            "a--=b\n" to "--", "a---=b\n" to "---",
            "a-->!b\n" to "-->", "a!-->b\n" to "-->",
            "a --< b\n" to "--", "a -->- b\n" to "-->",
            "a -->< b\n" to "-->", "a -->> b\n" to "-->",
        )) {
            val snapshot = CarveTextMateTokenizer.snapshot(source)
            assertTrue("dash after operator must be scoped: $snapshot",
                Regex("(?m)^$run -> .*constant\\.character\\.entity\\.typography\\.carve$").containsMatchIn(snapshot))
        }
    }

    @Test
    fun rejectedRunsStayPlain() {
        val refused = listOf("<->", "<=>", "---->", "-------->", "<====", "!==", ">>=", "=>=")
        for (run in refused) {
            val snapshot = CarveTextMateTokenizer.snapshot("a $run b\n")
            assertFalse("$run should stay plain: $snapshot", snapshot.contains("typography.carve"))
        }
    }
}
