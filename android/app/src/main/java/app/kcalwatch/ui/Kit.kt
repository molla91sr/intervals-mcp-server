package app.kcalwatch.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import app.kcalwatch.R
import app.kcalwatch.widget.Lcd

/** The few pieces that the screens are made of, in the look of the widget. */
class Kit(private val context: Context) {
    private val letters: Typeface = ResourcesCompat.getFont(context, R.font.atkinson_bold)!!
    private val digits: Typeface = ResourcesCompat.getFont(context, R.font.dseg7_bold)!!

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    /** A part of the grey-green display. */
    fun glass() = column().apply {
        background = shape(Lcd.GLASS, 14, Lcd.BLUE)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(14)
    }

    fun title(text: String) = label(text, 20f)

    fun label(text: String, size: Float = 16f, color: Int = Lcd.INK) = TextView(context).apply {
        this.text = text
        textSize = size
        typeface = letters
        setTextColor(color)
        setPadding(0, dp(3), 0, dp(3))
    }

    fun hint(text: String) = label(text, 14f, Lcd.INK_SOFT)

    fun number(text: String, size: Float) = label(text, size).apply { typeface = digits }

    fun button(text: String, color: Int = Lcd.KEY, onClick: () -> Unit) = Button(context).apply {
        this.text = text
        textSize = 16f
        typeface = letters
        isAllCaps = false
        minHeight = dp(52)
        stateListAnimator = null
        setTextColor(Lcd.CASE_TEXT)
        background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape(color, 12), null)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        }
        setOnClickListener { onClick() }
    }

    fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(context).apply {
        this.hint = hint
        textSize = 16f
        typeface = letters
        inputType = type
        setTextColor(Lcd.INK)
        setHintTextColor(0x99303828.toInt())
        background = shape(0x33FFFFFF, 8, Lcd.RULE)
        setPadding(dp(12), dp(11), dp(12), dp(11))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(4)
            bottomMargin = dp(8)
        }
    }

    fun shape(color: Int, radius: Int, edge: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        edge?.let { setStroke(dp(1), it) }
    }

    /** Fills the activity with a scrolling column that stays clear of the bars and the keyboard. */
    fun screen(activity: ComponentActivity, body: LinearLayout) {
        // Without this, Android 14 and older keep the bars to themselves and never report them below.
        activity.enableEdgeToEdge(SystemBarStyle.dark(Lcd.CASE), SystemBarStyle.dark(Lcd.CASE))
        val margin = dp(16)
        val scroll = ScrollView(context).apply {
            setBackgroundColor(Lcd.CASE)
            clipToPadding = false
            setPadding(margin, margin, margin, margin)
            addView(body)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.updatePadding(margin + bars.left, margin + bars.top, margin + bars.right, margin + bars.bottom)
            insets
        }
        activity.setContentView(scroll)
    }
}

fun <T : View> T.weighted(weight: Float): T = apply {
    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, weight)
}
