package app.hesba

data class Ride(
    val fare: Double,
    val pickupKm: Double,
    val tripKm: Double,      // 0 on list cards that only show the pickup distance
    val pickupMin: Double,
    val tripMin: Double,
    val rating: Double?,
    val trips: Int?,
    val ageMin: Double?,
    val text: String
)

/**
 * Turns the visible text lines of a request (card or full screen) into a Ride.
 * Heuristic reader: every ride app words and lays out its screen differently, so expect to
 * tune these patterns against real screens (use the "غلط؟" reports from the bar).
 */
object RideParser {
    private const val AR_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private const val NUM = """(\d+(?:[.,]\d+)?)"""
    private val ci = RegexOption.IGNORE_CASE

    val priceAfter = Regex(NUM + """\s*(?:ج\.?\s?م\.?|جنيه|EGP|E£|LE|£)""", ci)
    val priceBefore = Regex("""(?:EGP|E£|LE|£|ج\.?\s?م\.?)\s*""" + NUM, ci)
    val km = Regex(NUM + """\s*(?:km|كم|كيلو)""", ci)
    private val meters = Regex("""(\d+)\s*(?:m|متر)(?![\p{L}])""", ci)
    private val mins = Regex("""(\d+)\s*(?:min|mins|دقيقة|دقائق|د)(?![\p{L}])""", ci)
    private val age = Regex("""(?:منذ|قبل)\s*(\d+)\s*(?:min|mins|دقيقة|دقائق|د)(?![\p{L}])|(\d+)\s*(?:min|mins)\s*ago""", ci)
    private val ratingLine = Regex("""^\s*([1-5](?:\.\d{1,2})?)\s*(?:★|⭐)?\s*$""")
    private val tripsParen = Regex("""^\(\s*(\d{1,5})\s*\)$""")
    private val tripsWord = Regex("""(\d{1,5})\s*(?:رحلة|رحلات|trips?|rides?)""", ci)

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

    fun hasPrice(raw: String): Boolean {
        val t = norm(raw)
        return priceAfter.containsMatchIn(t) || priceBefore.containsMatchIn(t)
    }

    fun hasDistance(raw: String): Boolean {
        val t = norm(raw)
        return km.containsMatchIn(t) || meters.containsMatchIn(t)
    }

    private fun toNum(s: String): Double {
        val t = if (Regex("""^\d{1,3},\d{3}$""").matches(s)) s.replace(",", "") else s.replace(',', '.')
        return t.toDoubleOrNull() ?: 0.0
    }

    /** detail = the full request screen (distances are pickup then trip); otherwise a list card. */
    fun parse(texts: List<String>, detail: Boolean): Ride? {
        var fare = 0.0
        val dists = ArrayList<Double>()
        val times = ArrayList<Double>()
        var rating: Double? = null
        var trips: Int? = null
        var ageMin: Double? = null
        val all = StringBuilder()

        for (raw in texts) {
            val t = norm(raw).trim()
            if (t.isEmpty()) continue
            all.append(t).append(' ')

            val am = age.find(t)
            if (am != null) {
                ageMin = (am.groupValues[1].ifEmpty { am.groupValues[2] }).toDoubleOrNull()
                continue
            }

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
                if (trips == null) (tripsParen.find(t) ?: tripsWord.find(t))?.let { trips = it.groupValues[1].toIntOrNull() }
            } else if (trips == null) {
                tripsWord.find(t)?.let { trips = it.groupValues[1].toIntOrNull() }
            }
        }

        if (fare <= 0.0 || dists.isEmpty()) return null
        val pickupKm: Double
        val tripKm: Double
        if (detail) {
            if (dists.size >= 2) { pickupKm = dists[0]; tripKm = dists[1] } else { pickupKm = 0.0; tripKm = dists[0] }
        } else {
            pickupKm = dists[0]; tripKm = if (dists.size >= 2) dists[1] else 0.0
        }
        val pickupMin: Double
        val tripMin: Double
        if (times.size >= 2) { pickupMin = times[0]; tripMin = times[1] }
        else if (detail) { pickupMin = 0.0; tripMin = times.firstOrNull() ?: 0.0 }
        else { pickupMin = times.firstOrNull() ?: 0.0; tripMin = 0.0 }
        return Ride(fare, pickupKm, tripKm, pickupMin, tripMin, rating, trips, ageMin, all.toString())
    }
}
