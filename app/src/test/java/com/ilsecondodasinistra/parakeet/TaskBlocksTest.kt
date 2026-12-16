package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.Task
import com.ilsecondodasinistra.parakeet.domain.TaskOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBlocksTest {
    private val catalog = (1..12).map { Task(it.toLong(), "T$it", 10, true) } + Task(99, "Cuscinetto", 5, true, buffer = true)

    @Test fun theFirstActivityAndTheCushionAreNeverInner() {
        val order = listOf(1L, 2L, 3L, 99L)
        assertEquals(setOf(2L), TaskOrder.cleanAlongside(order, setOf(1L, 2L, 99L), catalog))
    }

    @Test fun aBlockHoldsAtMostEightInnerOnes() {
        val order = (1L..11L).toList()
        // the ninth inner one (10) starts a block of its own; 11 is inside that one
        assertEquals((2L..9L).toSet() + 11L, TaskOrder.cleanAlongside(order, (2L..11L).toSet(), catalog))
    }

    @Test fun groupingNeverChangesThePlan() {
        val order = listOf(1L, 2L, 3L)
        // 10 + 10 + 10, whether or not 2 is done together with 1: the wake-up time does not move
        assertEquals(30, TaskOrder.minutes(order, emptySet(), catalog))
        assertEquals(30, TaskOrder.minutes(order, setOf(2L), catalog))
        assertEquals(30, TaskOrder.minutes(order, setOf(2L, 3L), catalog))
    }

    @Test fun aBlockTakesTheTimeOfAllItsActivities() {
        val order = listOf(1L, 2L, 3L, 4L, 5L)
        // 1 + 2,3 inner ; 4 ; 5 + nothing: only the heads that have inner ones are listed
        assertEquals(mapOf(1L to 30), TaskOrder.blockMinutes(order, setOf(2L, 3L), catalog))
        assertEquals(mapOf(1L to 20, 4L to 20), TaskOrder.blockMinutes(order, setOf(2L, 5L), catalog))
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

    @Test fun aHeadDraggedUpPastABlockJumpsOverAllOfIt() {
        // 1 + 2,3,4 inner ; 5 ; 6: dragging 5 up over the last inner row must not land in the middle of the block
        val order = (1L..6L).toList()
        val inner = setOf(2L, 3L, 4L)
        assertEquals(listOf(5L, 1L, 2L, 3L, 4L, 6L), TaskOrder.moveBlock(order, inner, 4, 3))
        assertEquals(listOf(5L, 1L, 2L, 3L, 4L, 6L), TaskOrder.moveBlock(order, inner, 4, 2))
        assertEquals(listOf(5L, 1L, 2L, 3L, 4L, 6L), TaskOrder.moveBlock(order, inner, 4, 0))
    }

    @Test fun anInnerRowDraggedOutOfItsBlockBecomesAHead() {
        val order = (1L..5L).toList()
        val inner = setOf(2L, 3L) // 1 + 2,3 ; 4 ; 5
        // 3 dropped under 4: it must not become an inner row of 4
        val (down, downFlags) = TaskOrder.moveRow(order, inner, 2, 3)
        assertEquals(listOf(1L, 2L, 4L, 3L, 5L), down)
        assertEquals(setOf(2L), downFlags)
        // within its block it stays inner
        val (within, withinFlags) = TaskOrder.moveRow(order, inner, 2, 1)
        assertEquals(listOf(1L, 3L, 2L, 4L, 5L), within)
        assertEquals(setOf(2L, 3L), withinFlags)
        // dragged up above its head it is a head of its own, and the old block keeps the rest
        val (up, upFlags) = TaskOrder.moveRow(order, inner, 1, 0)
        assertEquals(listOf(2L, 1L, 3L, 4L, 5L), up)
        assertEquals(setOf(3L), TaskOrder.cleanAlongside(up, upFlags, emptyList()))
    }

    @Test fun aHeadKeepsItsFlagsWhenMoved() {
        val order = (1L..5L).toList()
        val inner = setOf(2L)
        assertEquals(listOf(3L, 4L, 1L, 2L, 5L) to inner, TaskOrder.moveRow(order, inner, 0, 3))
    }

    // ---- groups ----
    private val groupCatalog = catalog + Task(50, "Mattina", 0, true, group = true) + Task(51, "Sera", 0, true, group = true)

    @Test fun theHeadOfAGroupIsNeverInner() {
        assertEquals(setOf(2L), TaskOrder.cleanAlongside(listOf(1L, 2L, 50, 3L), setOf(2L, 50L), groupCatalog))
    }

    @Test fun oldBlocksGetAHeadOfTheirOwnAndKeepTheirTime() {
        var next = 50L
        val (order, inner) = TaskOrder.groupBlocks(listOf(1L, 2L, 3L, 4L), setOf(2L, 3L), newHead = { next++ })
        assertEquals(listOf(50L, 1L, 2L, 3L, 4L), order)
        assertEquals(setOf(1L, 2L, 3L), inner) // the old head is now the first inner one
    }

    @Test fun theConnectorMakesAGroupOfTwoRowsUnderANewHead() {
        val (order, inner) = TaskOrder.grouped(listOf(1L, 2L, 3L), emptySet(), above = 2L, id = 3L, header = 50L)
        assertEquals(listOf(1L, 50L, 2L, 3L), order)
        assertEquals(setOf(2L, 3L), inner)
    }

    @Test fun takingAGroupApartKeepsItsActivitiesAsFreeRows() {
        val (order, inner) = TaskOrder.dissolved(listOf(1L, 50L, 2L, 3L, 4L), setOf(2L, 3L), 50L)
        assertEquals(listOf(1L, 2L, 3L, 4L), order)
        assertTrue(inner.isEmpty())
    }

    @Test fun aGroupWithOneActivityLeftDissolvesByItself() {
        val (order, inner, gone) = TaskOrder.settleGroups(listOf(50L, 1L, 2L, 3L), setOf(1L, 2L), groupCatalog)
        assertEquals(listOf(50L, 1L, 2L, 3L), order) // two inside: stays
        assertTrue(gone.isEmpty())
        val (order2, inner2, gone2) = TaskOrder.settleGroups(listOf(50L, 1L, 3L), setOf(1L), groupCatalog)
        assertEquals(listOf(1L, 3L), order2)
        assertTrue(inner2.isEmpty())
        assertEquals(setOf(50L), gone2)
    }
}
