package app.hesba

import android.content.Context

data class Rules(
    var ppk: Double = 8.0,        // target EGP per km
    var hour: Double = 120.0,     // minimum EGP per hour
    var pick: Double = 3.0,       // max pickup km
    var trip: Double = 25.0,      // max trip km
    var rating: Double = 4.6,     // min rider rating
    var trips: Int = 10,          // min rider trips
    var cost: Double = 2.5,       // car cost per km
    var comm: Double = 20.0,      // app commission %
    var words: String = "ركاب كتير, استنى", // skip words in rider note
    var debug: Boolean = false    // keep last screen text on the phone for tuning the reader
) {
    fun save(c: Context) {
        c.getSharedPreferences("hesba", Context.MODE_PRIVATE).edit()
            .putFloat("ppk", ppk.toFloat()).putFloat("hour", hour.toFloat())
            .putFloat("pick", pick.toFloat()).putFloat("trip", trip.toFloat())
            .putFloat("rating", rating.toFloat()).putInt("trips", trips)
            .putFloat("cost", cost.toFloat()).putFloat("comm", comm.toFloat())
            .putString("words", words).putBoolean("debug", debug)
            .apply()
    }

    companion object {
        fun load(c: Context): Rules {
            val p = c.getSharedPreferences("hesba", Context.MODE_PRIVATE)
            val d = Rules()
            return Rules(
                ppk = p.getFloat("ppk", d.ppk.toFloat()).toDouble(),
                hour = p.getFloat("hour", d.hour.toFloat()).toDouble(),
                pick = p.getFloat("pick", d.pick.toFloat()).toDouble(),
                trip = p.getFloat("trip", d.trip.toFloat()).toDouble(),
                rating = p.getFloat("rating", d.rating.toFloat()).toDouble(),
                trips = p.getInt("trips", d.trips),
                cost = p.getFloat("cost", d.cost.toFloat()).toDouble(),
                comm = p.getFloat("comm", d.comm.toFloat()).toDouble(),
                words = p.getString("words", d.words) ?: d.words,
                debug = p.getBoolean("debug", false)
            )
        }
    }
}
