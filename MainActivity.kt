package app.hesba

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var rules: Rules
    private lateinit var col: LinearLayout
    private val fields = ArrayList<Pair<EditText, (String) -> Unit>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rules = Rules.load(this)

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(32))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scroll = ScrollView(this).apply { addView(col) }
        setContentView(scroll)

        col.addView(text("حسبة الرحلة", 26f, true))
        col.addView(text(
            "التطبيق بيقرا الشاشة جوه تطبيقات التوصيل المدعومة بس (inDrive وUber وDiDi) " +
                "وبيعرض فقاعة فيها سعر الكيلو والأجر في الساعة وصافي الربح. " +
                "مش بيضغط ولا بيقبل ولا بيرفض ولا بيطلب كلمة سر. القراءة بتتم على جهازك.", 14f, false
        ))

        col.addView(Button(this).apply {
            text = "فعّل الخدمة من إعدادات إمكانية الوصول"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        col.addView(text("قواعدك", 18f, true))
        num("سعر الكيلو المستهدف (جنيه)", rules.ppk) { rules.ppk = it.toDoubleOrNull() ?: rules.ppk }
        num("أقل أجر في الساعة (جنيه)", rules.hour) { rules.hour = it.toDoubleOrNull() ?: rules.hour }
        num("أقصى مسافة لحد الراكب (كم)", rules.pick) { rules.pick = it.toDoubleOrNull() ?: rules.pick }
        num("أقصى مسافة للمشوار (كم)", rules.trip) { rules.trip = it.toDoubleOrNull() ?: rules.trip }
        num("أقل تقييم للراكب", rules.rating) { rules.rating = it.toDoubleOrNull() ?: rules.rating }
        num("أقل عدد رحلات للراكب", rules.trips.toDouble()) { rules.trips = it.toDoubleOrNull()?.roundToInt() ?: rules.trips }
        num("تكلفة الكيلو على العربية (جنيه)", rules.cost) { rules.cost = it.toDoubleOrNull() ?: rules.cost }
        num("عمولة التطبيق (%)", rules.comm) { rules.comm = it.toDoubleOrNull() ?: rules.comm }

        col.addView(text("كلمات تجاهل في ملاحظة الراكب (افصل بفاصلة)", 13f, false))
        val words = EditText(this).apply { setText(rules.words) }
        col.addView(words)

        val debug = CheckBox(this).apply {
            text = "احفظ آخر قراءة للشاشة على الجهاز (لضبط القارئ)"
            isChecked = rules.debug
        }
        col.addView(debug)

        col.addView(Button(this).apply {
            text = "حفظ القواعد"
            setOnClickListener {
                fields.forEach { (e, set) -> set(e.text.toString()) }
                rules.words = words.text.toString()
                rules.debug = debug.isChecked
                rules.save(this@MainActivity)
                Toast.makeText(this@MainActivity, "تم الحفظ", Toast.LENGTH_SHORT).show()
            }
        })
        col.addView(Button(this).apply {
            text = "نسخ آخر قراءة للشاشة"
            setOnClickListener {
                val d = getSharedPreferences("hesba", MODE_PRIVATE).getString("dump", null)
                if (d.isNullOrEmpty()) {
                    Toast.makeText(this@MainActivity, "مفيش قراءة محفوظة. فعّل الخيار وافتح طلب في تطبيق التوصيل.", Toast.LENGTH_LONG).show()
                } else {
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("dump", d))
                    Toast.makeText(this@MainActivity, "اتنسخت", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun dp(x: Int) = (x * resources.displayMetrics.density).roundToInt()

    private fun text(s: String, size: Float, bold: Boolean) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(10), 0, dp(6))
    }

    private fun num(label: String, value: Double, set: (String) -> Unit) {
        col.addView(text(label, 13f, false))
        val e = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (value % 1.0 == 0.0) value.toInt().toString() else value.toString())
        }
        col.addView(e)
        fields.add(e to set)
    }
}
