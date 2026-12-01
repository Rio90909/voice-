package com.example.ime

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Keyboard layouts, emoji categories, and local session clipboard history for the
 * VoicePilot Pro English Keyboard (strictly respects Incognito Mode).
 */
object KeyboardLayouts {
    val numberRow = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val qwertyRow1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    val qwertyRow2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    val qwertyRow3 = listOf("z", "x", "c", "v", "b", "n", "m")

    val symbolsPage1 = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
        listOf("*", "\"", "'", ":", ";", "!", "?", ",", ".")
    )

    val symbolsPage2 = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆"),
        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\"),
        listOf("%", "©", "®", "™", "✓", "[", "]", "<", ">")
    )

    val emojiList = listOf(
        "😊", "😂", "❤️", "👍", "🙏", "🔥", "✨", "🎉",
        "😍", "🥰", "😎", "🤔", "😢", "😅", "👏", "🙌",
        "💯", "✅", "⚡", "🚀", "💡", "📌", "🎤", "📱",
        "☀️", "🌙", "☕", "🍕", "🎂", "🎵", "💼", "🏠"
    )
}

object KeyboardClipboardStore {
    private val history = ArrayDeque<String>()

    fun record(text: String, incognitoMode: Boolean) {
        if (incognitoMode) return
        val trimmed = text.trim()
        if (trimmed.isBlank() || trimmed.length > 500) return
        history.remove(trimmed)
        history.addFirst(trimmed)
        while (history.size > 15) history.removeLast()
    }

    fun items(): List<String> = history.toList()

    fun clear() = history.clear()
}

/**
 * Reusable themed view factories for crisp modern keyboard keys, toolbar pills, emoji grid, and clipboard drawer.
 */
object KeyboardUiFactory {

    fun dp(density: Float, value: Float): Int = (value * density).toInt()

    fun createToolbarPill(
        context: Context,
        theme: KeyboardThemeStyle,
        density: Float,
        label: String,
        active: Boolean = false,
        activeColor: Int = theme.accentBgColor,
        textColorOverride: Int? = null,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(
            textColorOverride ?: if (active) android.graphics.Color.WHITE else theme.keyTextColor
        )
        background = theme.roundedDrawable(
            fillColor = if (active) activeColor else theme.keyBgColor,
            radiusDp = 10f,
            density = density,
            strokeColor = if (active) null else theme.keyBorderColor
        )
        setPadding(dp(density, 10f), 0, dp(density, 10f), 0)
        minWidth = 0
        minimumWidth = 0
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(density, 34f)
        ).apply {
            marginEnd = dp(density, 6f)
        }
        setOnClickListener { onClick() }
    }

    fun createKeyButton(
        context: Context,
        theme: KeyboardThemeStyle,
        density: Float,
        label: String,
        weight: Float = 1f,
        heightDp: Float = 44f,
        isSpecial: Boolean = false,
        isAccent: Boolean = false,
        textSizeSp: Float = 17f,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        typeface = if (isSpecial || isAccent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(
            when {
                isAccent -> android.graphics.Color.WHITE
                isSpecial -> theme.accentTextColor
                else -> theme.keyTextColor
            }
        )
        background = theme.roundedDrawable(
            fillColor = when {
                isAccent -> theme.accentBgColor
                isSpecial -> theme.specialKeyBgColor
                else -> theme.keyBgColor
            },
            radiusDp = 9f,
            density = density,
            strokeColor = if (isAccent) null else theme.keyBorderColor
        )
        setPadding(0, 0, 0, 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, dp(density, heightDp), weight).apply {
            marginStart = dp(density, 2.5f)
            marginEnd = dp(density, 2.5f)
        }
        // v3 Phase 3 fix #33 — key-press animation: the key dips in (scale
        // 0.92, transform only, ~60 ms) while pressed and springs back
        // (~120 ms) on release. It never blocks the tap — the listener
        // returns false so the click still fires.
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(60L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                }
            }
            false
        }
        setOnClickListener { onClick() }
    }

    /**
     * v3 FINAL keyboard — letter key with a small deep-pink number in the
     * top-right corner (Q=1, W=2, E=3, R=4, T=5, Y=6, U=7, I=8, O=9, P=0).
     * Tap types the letter; LONG-PRESS types the corner number — there is no
     * separate number row any more. The corner label is a plain TextView over
     * the key (not clickable), so touches fall through to the key itself.
     */
    fun createLetterKeyButton(
        context: Context,
        theme: KeyboardThemeStyle,
        density: Float,
        label: String,
        cornerLabel: String? = null,
        weight: Float = 1f,
        heightDp: Float = 44f,
        textSizeSp: Float = 17f,
        onClick: () -> Unit,
        onLongPress: (() -> Unit)? = null
    ): View {
        val frame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(density, heightDp), weight).apply {
                marginStart = dp(density, 2.5f)
                marginEnd = dp(density, 2.5f)
            }
        }
        val key = createKeyButton(
            context = context,
            theme = theme,
            density = density,
            label = label,
            weight = 1f,
            heightDp = heightDp,
            textSizeSp = textSizeSp,
            onClick = onClick
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        frame.addView(key)
        if (cornerLabel != null) {
            frame.addView(TextView(context).apply {
                text = cornerLabel
                setTextColor(theme.accentTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    topMargin = dp(density, 3f)
                    rightMargin = dp(density, 5f)
                }
            })
        }
        if (onLongPress != null) {
            key.setOnLongClickListener { onLongPress(); true }
        }
        return frame
    }

    fun buildEmojiDrawer(
        context: Context,
        theme: KeyboardThemeStyle,
        density: Float,
        onPickEmoji: (String) -> Unit,
        onBackToText: () -> Unit
    ): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(density, 4f), dp(density, 2f), dp(density, 4f), dp(density, 6f))
        }
        header.addView(TextView(context).apply {
            text = "Emoji Picker"
            setTextColor(theme.mutedTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(
            createToolbarPill(context, theme, density, "ABC Text", active = true) { onBackToText() }
        )
        root.addView(header)

        val rows = KeyboardLayouts.emojiList.chunked(8)
        for (rowItems in rows) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(density, 5f) }
            }
            for (emoji in rowItems) {
                row.addView(
                    createKeyButton(
                        context = context,
                        theme = theme,
                        density = density,
                        label = emoji,
                        heightDp = 42f,
                        textSizeSp = 20f
                    ) { onPickEmoji("$emoji ") }
                )
            }
            root.addView(row)
        }
        return root
    }

    fun buildClipboardDrawer(
        context: Context,
        theme: KeyboardThemeStyle,
        density: Float,
        items: List<String>,
        onPasteItem: (String) -> Unit,
        onClearHistory: () -> Unit,
        onBackToText: () -> Unit
    ): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(density, 212f)
            )
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(density, 4f), dp(density, 2f), dp(density, 4f), dp(density, 6f))
        }
        header.addView(TextView(context).apply {
            text = "Clipboard History (${items.size})"
            setTextColor(theme.mutedTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (items.isNotEmpty()) {
            header.addView(
                createToolbarPill(context, theme, density, "Clear") { onClearHistory() }
            )
        }
        header.addView(
            createToolbarPill(context, theme, density, "ABC Text", active = true) { onBackToText() }
        )
        root.addView(header)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        if (items.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "Nothing copied yet. Copy any text on your phone and tap here to paste it."
                setTextColor(theme.mutedTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(density, 12f), dp(density, 24f), dp(density, 12f), dp(density, 24f))
                gravity = Gravity.CENTER
            })
        } else {
            for (clip in items) {
                val card = TextView(context).apply {
                    text = clip.replace("\n", " ").take(120)
                    setTextColor(theme.keyTextColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 2
                    background = theme.roundedDrawable(theme.keyBgColor, 10f, density, theme.keyBorderColor)
                    setPadding(dp(density, 12f), dp(density, 10f), dp(density, 12f), dp(density, 10f))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(density, 6f) }
                    setOnClickListener { onPasteItem(clip) }
                }
                list.addView(card)
            }
        }
        scroll.addView(list)
        root.addView(scroll)
        return root
    }
}
