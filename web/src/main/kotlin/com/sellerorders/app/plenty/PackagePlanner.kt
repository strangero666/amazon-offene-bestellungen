package com.sellerorders.app.plenty

/**
 * Teilt Auftragspositionen auf Pakete auf, anhand von „max. Stück pro Paket“ je Artikel (Variante).
 *
 * Jedes Stück eines Artikels belegt 1/max eines Pakets. Pakete werden der Reihe nach aufgefüllt
 * (größte Artikel zuerst), gemischte Pakete sind erlaubt. Artikel ohne hinterlegte Grenze
 * belegen keinen Platz und kommen ins erste Paket.
 */
object PackagePlanner {
    data class Line(
        val orderItemId: Int,
        val variationId: Int,
        val name: String,
        val quantity: Int,
    )

    data class PackageLine(val line: Line, val quantity: Int)

    data class Plan(val packages: List<List<PackageLine>>) {
        val packageCount: Int get() = packages.size
        val needsSplit: Boolean get() = packages.size > 1
    }

    private const val EPS = 1e-9

    fun plan(lines: List<Line>, maxPerPackage: Map<Int, Int>): Plan {
        val limited = lines.filter { (maxPerPackage[it.variationId] ?: 0) > 0 && it.quantity > 0 }
        val unlimited = lines.filter { (maxPerPackage[it.variationId] ?: 0) <= 0 && it.quantity > 0 }

        val fill = mutableListOf<Double>()
        val content = mutableListOf<MutableMap<Line, Int>>()

        // Artikel mit dem größten Platzbedarf je Stück zuerst
        for (line in limited.sortedBy { maxPerPackage.getValue(it.variationId) }) {
            val unit = 1.0 / maxPerPackage.getValue(line.variationId)
            var remaining = line.quantity
            var i = 0
            while (remaining > 0) {
                if (i == fill.size) {
                    fill += 0.0
                    content += linkedMapOf()
                }
                val free = 1.0 - fill[i]
                val fits = minOf(remaining, Math.floor(free / unit + EPS).toInt())
                if (fits > 0) {
                    fill[i] += fits * unit
                    content[i][line] = (content[i][line] ?: 0) + fits
                    remaining -= fits
                }
                i++
            }
        }
        if (content.isEmpty()) content += linkedMapOf()
        unlimited.forEach { content[0][it] = it.quantity }

        // Positionen in Auftragsreihenfolge anzeigen
        val order = lines.withIndex().associate { it.value to it.index }
        return Plan(content.map { pkg ->
            pkg.entries.sortedBy { order[it.key] ?: 0 }.map { PackageLine(it.key, it.value) }
        })
    }
}
