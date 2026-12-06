package app.hesba

import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.max

enum class State { GOOD, THINK, SKIP, OPEN, WAIT }

data class Verdict(
    val state: State,
    val label: String,
    val reason: String,
    val ppk: Double,
    val perHour: Double,
    val net: Double,
    val minOffer: Double,
    val total: Double,
    val road: String,
    val failed: List<String>
)

object Calculator {
    private val multiRx = Regex("""(?:وجهتين|وجهات|\b[2-9]\s*(?:stops|وجهات)|stops)""", RegexOption.IGNORE_CASE)

    fun vehicleDefault(v: String) = when (v) { "moto" -> 3.0; "scooter" -> 2.5; else -> 8.0 }

    fun costPerKm(c: Cfg): Double {
        val cons = c.d("consumption", vehicleDefault(c.s("vehicle", "car")))
        return c.d("fuelPrice", 0.0) * cons / 100.0 + c.d("maintenance", 0.0)
    }

    private fun words(c: Cfg, app: String) =
        (c.s("words", "") + "," + c.s("apps.$app.words", ""))
            .split(',', '،', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    private fun areaHit(items: List<JSONObject>, text: String) = items.any {
        it.optString("keywords", it.optString("name")).split(',', '،')
            .map { k -> k.trim().lowercase() }.filter { k -> k.isNotEmpty() }
            .any { k -> text.contains(k) }
    }

    private fun payment(text: String): String? = when {
        Regex("""انستا|instapay""").containsMatchIn(text) -> "instapay"
        Regex("""محفظ|wallet|فودافون كاش|vodafone cash""").containsMatchIn(text) -> "wallet"
        Regex("""بطاق|كارت|card|visa|فيزا""").containsMatchIn(text) -> "card"
        Regex("""كاش|نقد|cash""").containsMatchIn(text) -> "cash"
        else -> null
    }

    fun evaluate(r: Ride, c: Cfg, app: String): Verdict {
        val text = r.text.lowercase()
        val isList = r.tripKm <= 0.0
        val comm = c.d("apps.$app.commission", 0.0)
        val eff = if (c.s("ppkBasis", "gross") == "net") r.fare * (1 - comm / 100.0) else r.fare
        val free = when (c.s("pickCount", "always")) { "from1" -> 1.0; "from2" -> 2.0; "from3" -> 3.0; else -> 0.0 }
        val billable = (if (r.pickupKm <= free) 0.0 else r.pickupKm) + r.tripKm
        val total = r.pickupKm + r.tripKm
        val hours = (r.pickupMin + r.tripMin) / 60.0

        val prefer = areaHit(c.list("areas.prefer"), text)
        val avoid = areaHit(c.list("areas.avoid"), text)

        var req = c.d("minPpk", 0.0)
        val longTrip = c.b("longOn", false) && r.tripKm >= c.d("longKm", 15.0)
        if (longTrip && c.d("longPpk", 0.0) > 0) req = c.d("longPpk", req)
        if (prefer) req *= 0.9

        val hard = ArrayList<String>()
        val soft = ArrayList<String>()

        fun range(v: Double, min: Double, max: Double, name: String) {
            if (max > 0 && v > max) hard.add("$name أطول من حدك")
            if (min > 0 && v > 0 && v < min) hard.add("$name أقصر من حدك")
        }
        if (!isList) range(total, c.d("totalMin", 0.0), c.d("totalMax", 0.0), "المسافة الكلية")
        range(r.pickupKm, c.d("pickMin", 0.0), c.d("pickMax", 0.0), "الاستلام")
        if (!isList) range(r.tripKm, c.d("tripMin", 0.0), c.d("tripMax", 0.0), "المشوار")

        r.rating?.let { if (it < c.d("minRating", 0.0)) hard.add("تقييم ضعيف") }
        val minTrips = c.d("apps.$app.minTrips", 0.0)
        r.trips?.let { if (minTrips > 0 && it < minTrips) hard.add("رحلات الراكب قليلة") }
        val maxPickMin = c.d("apps.$app.maxPickMin", 0.0)
        if (maxPickMin > 0 && r.pickupMin > maxPickMin) hard.add("استلام بعيد بالدقايق")

        payment(text)?.let { if (!c.b("pays.$it", true)) hard.add("طريقة الدفع") }
        words(c, app).firstOrNull { text.contains(it) }?.let { hard.add("كلمة تجاهل: $it") }
        if (c.s("apps.$app.multiDest", "normal") == "skip" && multiRx.containsMatchIn(text)) hard.add("أكتر من وجهة")
        if (avoid) hard.add("منطقة مستبعدة")

        val stale = c.d("apps.$app.staleMin", 0.0)
        r.ageMin?.let { if (stale > 0 && it > stale) soft.add("طلب قديم") }
        if (app == "uber" && longTrip && c.s("apps.uber.longFlag", "normal") == "warn") soft.add("مشوار طويل")

        val ppk = if (!isList && billable > 0) eff / billable else 0.0
        val perHour = if (!isList && hours > 0) eff / hours else 0.0
        val cost = costPerKm(c)
        val net = r.fare - r.fare * comm / 100.0 - total * cost

        if (!isList && req > 0 && ppk < req) soft.add("سعر الكيلو")
        val hourMin = c.d("hourMin", 0.0)
        if (!isList && hourMin > 0 && hours > 0 && perHour < hourMin) soft.add("الأجر في الساعة")
        if (!isList && cost > 0 && net <= 0) hard.add("الصافي صفر")

        val speed = if (r.tripMin > 0) r.tripKm / (r.tripMin / 60.0) else 0.0
        val road = when { r.tripMin <= 0 -> "—"; speed >= 30 -> "سهل"; speed >= 18 -> "متوسط"; else -> "زحمة" }

        val baseNeed = max(req * billable, hourMin * hours)
        val gross = if (c.s("ppkBasis", "gross") == "net" && comm < 100) baseNeed / (1 - comm / 100.0) else baseNeed
        val minOffer = if (gross > 0) ceil(gross / 5.0) * 5.0 else 0.0

        val failed = hard + soft
        val state = when {
            hard.isNotEmpty() -> State.SKIP
            isList -> if (r.pickupKm > 0) State.OPEN else State.WAIT
            soft.isNotEmpty() || road == "زحمة" -> State.THINK
            else -> State.GOOD
        }
        val label = when (state) {
            State.GOOD -> "اقبله"
            State.THINK -> "فكّر الأول"
            State.SKIP -> "سيبه"
            State.OPEN -> "افتحه وشوف المشوار"
            State.WAIT -> "استنى التفاصيل"
        }
        val reason = failed.firstOrNull() ?: if (road == "زحمة") "طريق زحمة" else ""
        return Verdict(state, label, reason, ppk, perHour, net, minOffer, total, road, failed)
    }
}
