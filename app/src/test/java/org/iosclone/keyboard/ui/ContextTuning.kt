package org.iosclone.keyboard.ui

import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Package 9, change 2: tunes the weight of the previous words (contextLambda) and of the word
 * after the cursor (nextWeight) on one half of the held-out sentences and reports the other half
 * (app/build/context-tuning.txt). Run with -Dac.tune=true; needs /tmp/tatoeba-ctx.txt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContextTuning {
    @Test fun tune() {
        Assume.assumeTrue(System.getProperty("ac.tune") == "true")
        val e = AutocorrectReport.engine()
        val train = AutocorrectReport.contextTypos(0, 800, 11)
        val test = AutocorrectReport.contextTypos(1, 1000, 31)
        Assume.assumeTrue(train.isNotEmpty())
        val base = e.autocorrectTuning
        val sb = StringBuilder()
        fun obj(mode: Int): Double { val s = AutocorrectReport.scoreInContext(e, train, mode); return (s.fixed - 3.0 * s.wrong + 0.3 * s.inBar).toDouble() / s.n }
        var bestL = base.contextLambda; var bestO = Double.NEGATIVE_INFINITY
        for (l in listOf(0.15, 0.25, 0.35, 0.45, 0.55, 0.65, 0.75)) {
            e.autocorrectTuning = base.copy(contextLambda = l)
            val o = obj(1); sb.append("lambda=$l obj=${"%.4f".format(o)} test=${AutocorrectReport.scoreInContext(e, test, 1)}\n")
            if (o > bestO) { bestO = o; bestL = l }
        }
        var bestN = 0.0; bestO = Double.NEGATIVE_INFINITY
        for (nw in listOf(0.0, 0.1, 0.2, 0.3, 0.45, 0.6, 0.8, 1.0)) {
            e.autocorrectTuning = base.copy(contextLambda = bestL, nextWeight = nw)
            val o = obj(2); sb.append("lambda=$bestL next=$nw obj=${"%.4f".format(o)} test=${AutocorrectReport.scoreInContext(e, test, 2)}\n")
            if (o > bestO) { bestO = o; bestN = nw }
        }
        e.autocorrectTuning = base.copy(contextLambda = bestL, nextWeight = bestN)
        sb.append("best lambda=$bestL next=$bestN\n")
        sb.append("plain typos with these: ${AutocorrectReport.score(e, AutocorrectReport.typos(21, 600), true)}\n")
        File("build/context-tuning.txt").writeText(sb.toString())
    }
}
