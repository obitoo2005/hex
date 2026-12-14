package ly.anoma.hex.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import ly.anoma.hex.R
import ly.anoma.hex.useInter

/** Fork: live translation. While a translated dictation records and transcribes, this takes the keys' place and shows
 * the English so far ([show]), newest words in view; the text goes into the field only with ✓, as before. */
internal class LivePanel(context: Context) : ScrollView(context) {
    private val text = TextView(context).apply {
        useInter(500)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setLineSpacing(0f, 1.2f)
        gravity = Gravity.START or Gravity.TOP
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = true
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setBackgroundColor(context.getColor(R.color.keyboard))
        addView(text, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** [value] in full, or the waiting [hint] (a quieter colour) before any English arrived. */
    fun show(value: String, hint: Boolean) {
        text.setTextColor(context.getColor(if (hint) R.color.quiet else R.color.ink))
        if (text.text?.toString() == value) return
        text.text = value
        post { scrollTo(0, maxOf(0, text.height - height)) }
    }
}
