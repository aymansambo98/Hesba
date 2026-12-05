package app.hesba

import kotlin.math.ceil
import kotlin.math.max

enum class State { GOOD, WARN, BAD }

data class Ride(
    val fare: Double,
    val pickupKm: Double,
    val tripKm: Double,
    val pickupMin: Double,
    val tripMin: Double,
    val rating: Double?,
    val trips: Int?,
    val text: String
)

data class Verdict(
    val state: State,
    val ppk: Double,
    val perHour: Double,   // 0 when minutes are unknown
    val net: Double,
    val minOffer: Double,
    val failed: List<String>
)

object Calculator {
    fun evaluate(r: Ride, rules: Rules): Verdict {
        val total = r.pickupKm + r.tripKm
        val hours = (r.pickupMin + r.tripMin) / 60.0
        val ppk = if (total > 0) r.fare / total else 0.0
        val perHour = if (hours > 0) r.fare / hours else 0.0
        val net = r.fare - r.fare * rules.comm / 100.0 - total * rules.cost
        val minOffer = ceil(max(rules.ppk * total, rules.hour * hours) / 5.0) * 5.0

        val soft = ArrayList<String>()
        val hard = ArrayList<String>()
        if (ppk < rules.ppk) soft.add("سعر الكيلو")
        if (hours > 0 && perHour < rules.hour) soft.add("الأجر في الساعة")
        if (r.pickupKm > rules.pick) hard.add("بعيد عن الراكب")
        if (r.tripKm > rules.trip) hard.add("مشوار طويل")
        if (r.rating != null && r.rating < rules.rating) hard.add("تقييم الراكب")
        if (r.trips != null && r.trips < rules.trips) hard.add("رحلات الراكب")
        val note = r.text.lowercase()
        rules.words.split(',', '،').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .firstOrNull { note.contains(it) }?.let { hard.add("كلمة تجاهل: $it") }
        if (net <= 0) hard.add("صافي الربح صفر")

        val state = when {
            hard.isNotEmpty() -> State.BAD
            soft.isNotEmpty() -> State.WARN
            else -> State.GOOD
        }
        return Verdict(state, ppk, perHour, net, minOffer, hard + soft)
    }
}
