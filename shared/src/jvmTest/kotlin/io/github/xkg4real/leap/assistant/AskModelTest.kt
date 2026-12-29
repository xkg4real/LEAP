package io.github.xkg4real.leap.assistant

import kotlin.math.abs
import kotlin.test.*

/** 기기에서 도는 계산이 배운 곳의 계산과 같은지. ask-golden은 ml/ask의 스크립트가 적은 100문장의 중간 값이다. */
class AskModelTest {
    private val rows = TalkRecords.rowsKeepingBlank("ask-golden")

    @Test fun theDeviceCountsExactlyWhatTheTrainingScriptCounted() {
        assertEquals(100, rows.size)
        val model = AskModel.shared
        for ((said, features, sums, top, names) in rows) {
            val found = AskModel.features(said, 14)
            assertEquals(features, found.joinToString(" "), said)
            val added = model.sums(found)
            assertEquals(sums, added.joinToString(" "), said)
            assertEquals(names, model.names(said).joinToString("|").ifEmpty { "-" }, said)
            val scores = model.scores(added, found.size)
            val expected = top.split(' ').map { it.split(':') }
            for ((code, score) in expected) assertTrue(abs(scores[Sense.valueOf(code.uppercase()).ordinal] - score.toDouble()) < 0.001, "$said $code")
            val read = model.read(said)
            if (found.isEmpty()) { assertTrue(read.isEmpty(), "읽을 글자가 없으면 뜻을 고르지 않는다"); continue }
            assertEquals(expected.map { it[0].uppercase() }, read.map { Sense.entries[it.code].name }, said)
            read.zip(expected).forEach { (mine, theirs) -> assertTrue(abs(mine.probability - theirs[2].toDouble()) < 0.001, said) }
        }
    }

    @Test fun everyCodeHasOneMeaningInTheSameOrder() {
        val codes = java.io.File("../ml/ask/codes.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.substringBefore('\t') }
        assertEquals(codes, Sense.entries.map { it.name.lowercase() })
        assertEquals(codes.size, AskModel.shared.codeCount)
    }
}
