package yair.rush

import org.json.JSONArray

/**
 * Where the offer's card goes over Kav's screen (OfferLayer), as Soldiers places its buttons: just above navigation's
 * card (the lowest card at least half the screen wide, below its top third), and above anything in the way there:
 * Kav's map buttons, and other extensions' buttons over the screen.
 */
object OfferPlace {
    class Box(val l: Int, val t: Int, val r: Int, val b: Int, val kind: String)

    /** No navigation card among the pieces: the card goes where navigation's card usually is (OfferLayer). */
    const val USUAL = -1

    /** Kav's pieces as boxes in the layer's pixels; dx, dy: where Kav's screen starts in the layer. */
    fun boxes(pieces: JSONArray, dx: Int = 0, dy: Int = 0): List<Box> = (0 until pieces.length()).mapNotNull { i ->
        val p = pieces.optJSONObject(i) ?: return@mapNotNull null
        val l = p.optInt("x") + dx; val t = p.optInt("y") + dy
        Box(l, t, l + p.optInt("w"), t + p.optInt("h"), p.optString("kind"))
    }

    /**
     * The card's top, in the layer's pixels; USUAL when there's no navigation card to go above; null when there's no
     * room for it above what's in the way. side: the card's margin at each side; others: other extensions' buttons.
     */
    fun top(kav: List<Box>, others: List<Box>, width: Int, height: Int, cardHeight: Int, side: Int, gap: Int): Int? {
        val card = kav.filter { it.kind == "card" && it.r - it.l >= width / 2 && it.t > height / 3 }.maxByOrNull { it.b }
            ?: return USUAL
        return above(card.t - gap, kav.filter { it !== card } + others, width, height, cardHeight, side, gap)
    }

    /** The card's top when its bottom is at most edge, moved up above what's in the way; null when there's no room. */
    fun above(edge: Int, inWay: List<Box>, width: Int, height: Int, cardHeight: Int, side: Int, gap: Int): Int? {
        var bottom = edge
        val left = side; val right = width - side
        repeat(6) {
            val hit = inWay.filter {
                (it.kind == "button" || it.kind == "card" || it.kind == "field") &&
                    it.l < right && left < it.r && it.t < bottom && bottom - cardHeight < it.b
            }
            if (hit.isEmpty()) return (bottom - cardHeight).takeIf { it >= height / 6 }
            bottom = hit.minOf { it.t } - gap
        }
        return null
    }
}
