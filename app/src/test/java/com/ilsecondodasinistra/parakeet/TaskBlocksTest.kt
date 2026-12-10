package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.Task
import com.ilsecondodasinistra.parakeet.domain.TaskOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskBlocksTest {
    private val catalog = (1..7).map { Task(it.toLong(), "T$it", 10, true) } + Task(9, "Cuscinetto", 5, true, buffer = true)

    @Test fun theFirstActivityAndTheCushionAreNeverInner() {
        val order = listOf(1L, 2L, 3L, 9L)
        assertEquals(setOf(2L), TaskOrder.cleanAlongside(order, setOf(1L, 2L, 9L), catalog))
    }

    @Test fun aBlockHoldsAtMostFourInnerOnes() {
        val order = (1L..7L).toList()
        // the fifth inner one (6) starts a block of its own; 7 is inside that one
        assertEquals(setOf(2L, 3L, 4L, 5L, 7L), TaskOrder.cleanAlongside(order, (2L..7L).toSet(), catalog))
    }

    @Test fun onlyHeadsTakeTime() {
        assertEquals(20, TaskOrder.minutes(listOf(1L, 2L, 3L), setOf(2L), catalog))
    }

    @Test fun blocksGroupAHeadWithItsInnerOnes() {
        assertEquals(listOf(listOf(1L, 2L, 3L), listOf(4L), listOf(5L, 6L)), TaskOrder.blocks((1L..6L).toList(), setOf(2L, 3L, 6L)))
    }

    @Test fun movingAHeadMovesItsBlock() {
        val order = (1L..5L).toList()
        val inner = setOf(2L) // block 1,2 ; then 3 ; 4 ; 5
        assertEquals(listOf(3L, 4L, 1L, 2L, 5L), TaskOrder.moveBlock(order, inner, 0, 3)) // down past 4
        assertEquals(listOf(4L, 1L, 2L, 3L, 5L), TaskOrder.moveBlock(order, inner, 3, 0)) // 4 up before the block
        assertEquals(order, TaskOrder.moveBlock(order, inner, 0, 1)) // dropped on its own inner row
    }

    @Test fun anInnerRowMovesAlone() {
        assertEquals(listOf(1L, 3L, 2L, 4L), TaskOrder.moveBlock(listOf(1L, 2L, 3L, 4L), setOf(2L), 1, 2))
    }
}
