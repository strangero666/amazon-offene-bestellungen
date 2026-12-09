package com.sellerorders.app.plenty

import org.junit.Assert.*
import org.junit.Test

class PackagePlannerTest {
    private val a = PackagePlanner.Line(1, 100, "Flasche", 10)
    private val b = PackagePlanner.Line(2, 200, "Deckel", 3)

    private fun qty(plan: PackagePlanner.Plan) = plan.packages.map { p -> p.associate { it.line.variationId to it.quantity } }

    @Test
    fun splitsSingleArticle() {
        val plan = PackagePlanner.plan(listOf(a), mapOf(100 to 4))
        assertEquals(listOf(mapOf(100 to 4), mapOf(100 to 4), mapOf(100 to 2)), qty(plan))
        assertTrue(plan.needsSplit)
    }

    @Test
    fun fitsInOneWhenSmall() {
        val plan = PackagePlanner.plan(listOf(a.copy(quantity = 3)), mapOf(100 to 4))
        assertEquals(1, plan.packageCount)
        assertFalse(plan.needsSplit)
    }

    @Test
    fun mixesArticlesByCapacity() {
        // 10 Flaschen (max 4) + 3 Deckel (max 6): 2,5 + 0,5 Pakete = 3 Pakete
        val plan = PackagePlanner.plan(listOf(a, b), mapOf(100 to 4, 200 to 6))
        assertEquals(3, plan.packageCount)
        assertEquals(10, plan.packages.flatten().filter { it.line == a }.sumOf { it.quantity })
        assertEquals(3, plan.packages.flatten().filter { it.line == b }.sumOf { it.quantity })
        assertEquals(mapOf(100 to 2, 200 to 3), qty(plan)[2])
    }

    @Test
    fun unlimitedGoesToFirstPackage() {
        val plan = PackagePlanner.plan(listOf(a, b), mapOf(100 to 5))
        assertEquals(2, plan.packageCount)
        assertEquals(mapOf(100 to 5, 200 to 3), qty(plan)[0])
    }

    @Test
    fun noLimitsMeansOnePackage() {
        val plan = PackagePlanner.plan(listOf(a, b), emptyMap())
        assertEquals(1, plan.packageCount)
    }
}
