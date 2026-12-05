package app.hesba

/**
 * Turns the visible text lines of a ride request screen into a Ride.
 * This is a heuristic reader: every ride app words and lays out its screen differently,
 * so expect to tune the patterns below against real screens (see the debug dump in the app).
 */
object RideParser {
    private const val AR_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private const val NUM = """(\d+(?:[.,]\d+)?)"""

    private val priceAfter = Regex(NUM + """\s*(?:ج\.?\s?م\.?|جنيه|EGP|E£|LE|£)""", RegexOption.IGNORE_CASE)
    private val priceBefore = Regex("""(?:EGP|E£|LE|£|ج\.?\s?م\.?)\s*""" + NUM, RegexOption.IGNORE_CASE)
    private val km = Regex(NUM + """\s*(?:km|كم|كيلو)""", RegexOption.IGNORE_CASE)
    private val meters = Regex("""(\d+)\s*(?:m|متر)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val mins = Regex("""(\d+)\s*(?:min|mins|دقيقة|دقائق|د)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val ratingLine = Regex("""^\s*([1-5](?:\.\d{1,2})?)\s*(?:★|⭐)?\s*$""")
    private val tripsParen = Regex("""^\(\s*(\d{1,5})\s*\)$""")
    private val tripsWord = Regex("""(\d{1,5})\s*(?:رحلة|رحلات|trips?|rides?)""", RegexOption.IGNORE_CASE)

    fun norm(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            val i = AR_DIGITS.indexOf(c)
            sb.append(
                when {
                    i >= 0 -> ('0' + i)
                    c == '٫' -> '.'
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun toNum(s: String): Double {
        val t = if (Regex("""^\d{1,3},\d{3}$""").matches(s)) s.replace(",", "") else s.replace(',', '.')
        return t.toDoubleOrNull() ?: 0.0
    }

    fun parse(texts: List<String>): Ride? {
        var fare = 0.0
        val dists = ArrayList<Double>()
        val times = ArrayList<Double>()
        var rating: Double? = null
        var trips: Int? = null
        val all = StringBuilder()

        for (raw in texts) {
            val t = norm(raw).trim()
            if (t.isEmpty()) continue
            all.append(t).append(' ')

            var matched = false
            if (fare == 0.0) {
                val m = priceAfter.find(t) ?: priceBefore.find(t)
                if (m != null) { fare = toNum(m.groupValues[1]); matched = true }
            }
            val kmHits = km.findAll(t).toList()
            if (kmHits.isNotEmpty()) {
                kmHits.forEach { dists.add(toNum(it.groupValues[1])) }
                matched = true
            } else {
                meters.findAll(t).forEach { dists.add(toNum(it.groupValues[1]) / 1000.0); matched = true }
            }
            mins.findAll(t).forEach { times.add(toNum(it.groupValues[1])); matched = true }

            if (!matched) {
                if (rating == null) ratingLine.find(t)?.let { rating = toNum(it.groupValues[1]) }
                if (trips == null) {
                    (tripsParen.find(t) ?: tripsWord.find(t))?.let { trips = it.groupValues[1].toIntOrNull() }
                }
            }
        }

        if (fare <= 0.0 || dists.isEmpty()) return null
        val pickupKm = if (dists.size >= 2) dists[0] else 0.0
        val tripKm = if (dists.size >= 2) dists[1] else dists[0]
        val pickupMin = if (times.size >= 2) times[0] else 0.0
        val tripMin = if (times.size >= 2) times[1] else times.firstOrNull() ?: 0.0
        return Ride(fare, pickupKm, tripKm, pickupMin, tripMin, rating, trips, all.toString())
    }
}
