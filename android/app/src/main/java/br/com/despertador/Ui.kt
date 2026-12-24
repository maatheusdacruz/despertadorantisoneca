package br.com.despertador

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.time.LocalDate

/*
 * Peças com que todas as telas são montadas (sem XML de layout): página, cartão, linha, botões e diálogos.
 * Cores em res/values(-night)/colors.xml.
 */

val Context.ink: Int get() = getColor(R.color.ink)
val Context.muted: Int get() = getColor(R.color.muted)
val Context.accent: Int get() = getColor(R.color.accent)
val Context.okColor: Int get() = getColor(R.color.ok)
val Context.warn: Int get() = getColor(R.color.warn)
val Context.danger: Int get() = getColor(R.color.danger)

private const val RIPPLE_ALPHA = 0x22000000
private const val RGB_MASK = 0x00FFFFFF

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun weighted() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

fun LinearLayout.addSpaced(view: View, topDp: Int = 12) {
    addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = context.dp(topDp)
    })
}

fun Context.column(build: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; build() }

fun Context.horizontal(build: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    build()
}

// ------------------------------------------------------------------- textos
/** Texto centralizado. */
fun Context.label(text: String = "", sizeSp: Float = 16f, color: Int = ink, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

/** Texto alinhado à esquerda. */
fun Context.text(s: String, sizeSp: Float = 16f, color: Int = ink, bold: Boolean = false): TextView =
    label(s, sizeSp, color, bold).apply { gravity = Gravity.START }

// ------------------------------------------------------------------ página
/** Página com título grande; [onBack] mostra a seta e [action] fica à direita do título. */
fun Context.page(title: String, onBack: (() -> Unit)? = null, action: View? = null, build: LinearLayout.() -> Unit): View = column {
    setPadding(dp(16), dp(12), dp(16), dp(32))
    if (onBack != null) addView(iconButton(R.drawable.ic_back, "Voltar", onBack))
    addView(horizontal {
        minimumHeight = dp(56)
        setPadding(dp(4), 0, 0, 0)
        addView(text(title, 30f, bold = true), weighted())
        action?.let { addView(it) }
    })
    build()
}

/** Título de um grupo de cartões. */
fun LinearLayout.addSection(title: String) = addSpaced(context.text(title, 14f, context.muted, bold = true).apply {
    setPadding(context.dp(4), 0, 0, 0)
}, 24)

private fun Context.rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
}

private fun Context.ripple(content: GradientDrawable?, radiusDp: Int) =
    RippleDrawable(ColorStateList.valueOf((accent and RGB_MASK) or RIPPLE_ALPHA), content, rounded(accent, radiusDp))

fun Context.card(build: LinearLayout.() -> Unit): LinearLayout = column {
    background = rounded(getColor(R.color.card), 20)
    clipToOutline = true
    setPadding(0, dp(4), 0, dp(4))
    build()
}

/** Cartão de destaque com um aviso; tocável se houver [onClick]. */
fun Context.notice(message: String, color: Int, onClick: (() -> Unit)? = null): View = text(message, 15f, color).apply {
    val fill = rounded(getColor(R.color.card), 16).apply { setStroke(dp(1), color) }
    background = if (onClick == null) fill else ripple(fill, 16)
    setPadding(dp(16), dp(12), dp(16), dp(12))
    onClick?.let { action -> setOnClickListener { action() } }
}

fun Context.hint(message: String): TextView = text(message, 14f, muted).apply { setPadding(dp(4), 0, dp(4), 0) }

// ------------------------------------------------------------------ linhas
/** Linha de cartão: título, detalhe embaixo e valor à direita. */
fun Context.row(title: String, detail: String? = null, value: String? = null, color: Int = ink, onClick: (() -> Unit)? = null): LinearLayout =
    horizontal {
        minimumHeight = dp(56)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        addView(column {
            addView(text(title, 16f, color))
            if (!detail.isNullOrEmpty()) addView(text(detail, 14f, muted))
        }, weighted())
        value?.let { v ->
            addView(text(v, 15f, accent, bold = true).apply {
                setPadding(dp(12), 0, 0, 0)
                gravity = Gravity.END
                maxWidth = dp(180)
            })
        }
        if (onClick != null) {
            background = ripple(null, 12)
            setOnClickListener { onClick() }
        }
    }

fun Context.switchRow(title: String, detail: String? = null, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val switch = MaterialSwitch(this).apply {
        contentDescription = title
        isChecked = checked
        // post: a linha é redesenhada na mudança, só depois de o toque terminar.
        setOnCheckedChangeListener { _, on -> post { onChange(on) } }
    }
    return row(title, detail) { switch.toggle() }.apply { addView(switch) }
}

// ------------------------------------------------------------------ botões
private fun MaterialButton.setup(label: String, onClick: () -> Unit) = apply {
    text = label
    textSize = 16f
    minimumHeight = context.dp(52)
    setOnClickListener { onClick() }
}

/** Ação principal da tela. */
fun Context.button(text: String, onClick: () -> Unit): MaterialButton = MaterialButton(this).setup(text, onClick)

fun Context.softButton(text: String, onClick: () -> Unit): MaterialButton =
    MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle).setup(text, onClick)

fun Context.textButton(text: String, color: Int = accent, onClick: () -> Unit): MaterialButton =
    MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).setup(text, onClick).apply { setTextColor(color) }

fun Context.iconButton(icon: Int, description: String, onClick: () -> Unit): View = ImageButton(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(ink)
    contentDescription = description
    background = ripple(null, 24)
    setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
}

/** Escolha única entre poucas opções, lado a lado. */
fun Context.segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit): View = MaterialButtonToggleGroup(this).apply {
    isSingleSelection = true
    isSelectionRequired = true
    val ids = options.map { option ->
        val button = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            id = View.generateViewId()
            text = option
            textSize = 14f
            setPadding(dp(4), paddingTop, dp(4), paddingBottom)
        }
        addView(button, weighted())
        button.id
    }
    check(ids[selected])
    addOnButtonCheckedListener { _, id, checked -> if (checked) post { onSelect(ids.indexOf(id)) } }
}

/** Bolinha que liga/desliga (dias da semana). */
fun Context.dayToggle(label: String, on: Boolean): TextView = label(label, 13f, bold = true).apply {
    height = dp(40)
    isClickable = true
    paintDayToggle(on)
}

fun TextView.paintDayToggle(on: Boolean) {
    isSelected = on
    setTextColor(context.getColor(if (on) R.color.on_accent else R.color.muted))
    background = context.rounded(context.getColor(if (on) R.color.accent else R.color.page), 20)
}

// ---------------------------------------------------------------- diálogos
fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

fun Context.confirm(message: String, action: String, onConfirm: () -> Unit) {
    MaterialAlertDialogBuilder(this).setMessage(message)
        .setPositiveButton(action) { _, _ -> onConfirm() }
        .setNegativeButton("Cancelar", null)
        .show()
}

fun Context.choose(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    MaterialAlertDialogBuilder(this).setTitle(title)
        .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which -> dialog.dismiss(); onPick(which) }
        .setNegativeButton("Cancelar", null)
        .show()
}

fun Context.numberDialog(title: String, values: List<Int>, current: Int, format: (Int) -> String, onPick: (Int) -> Unit) {
    val picker = NumberPicker(this).apply {
        minValue = 0
        maxValue = values.size - 1
        displayedValues = values.map(format).toTypedArray()
        value = values.indexOfFirst { it >= current }.takeIf { it >= 0 } ?: (values.size - 1)
        wrapSelectorWheel = false
    }
    MaterialAlertDialogBuilder(this).setTitle(title).setView(picker)
        .setPositiveButton("OK") { _, _ -> picker.clearFocus(); onPick(values[picker.value]) }
        .setNegativeButton("Cancelar", null)
        .show()
}

/** Escolhe um horário, em minutos do dia. */
fun Context.timeDialog(current: Int, onPick: (Int) -> Unit) {
    TimePickerDialog(this, { _, h, m -> onPick(h * 60 + m) }, current / 60, current % 60, true).show()
}

/** Escolhe uma data de hoje em diante. */
fun Context.dateDialog(current: LocalDate, title: String? = null, onPick: (LocalDate) -> Unit) {
    DatePickerDialog(this, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
        current.year, current.monthValue - 1, current.dayOfMonth).apply {
        title?.let(::setTitle)
        datePicker.minDate = System.currentTimeMillis() - 1000
    }.show()
}

/** Diálogo cujo botão principal só fecha se [onSave] devolver true (false = há erro a corrigir). */
fun Context.formDialog(title: String, onDelete: (() -> Unit)? = null, onSave: () -> Boolean, build: LinearLayout.() -> Unit): AlertDialog {
    val content = column { setPadding(dp(24), dp(8), dp(24), dp(8)); build() }
    val dialog = MaterialAlertDialogBuilder(this).setTitle(title)
        .setView(ScrollView(this).apply { addView(content) })
        .setPositiveButton("Salvar", null)
        .setNegativeButton("Cancelar", null)
        .apply { if (onDelete != null) setNeutralButton("Excluir") { _, _ -> onDelete() } }
        .create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (onSave()) dialog.dismiss() }
    }
    dialog.show()
    return dialog
}

fun Context.input(hint: String, value: String, multiline: Boolean = false): EditText = EditText(this).apply {
    this.hint = hint
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
        (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
    if (multiline) { minLines = 3; gravity = Gravity.TOP } else setSingleLine()
    setText(value)
    setSelection(text.length)
}

/** Pede um texto; com [required], não aceita vazio. */
fun Context.textDialog(title: String, hint: String, value: String, multiline: Boolean = false, required: Boolean = true, onSave: (String) -> Unit) {
    val field = input(hint, value, multiline)
    formDialog(title, onSave = {
        val typed = field.text.toString().trim()
        val ok = !required || typed.isNotEmpty()
        if (ok) onSave(typed) else toast("Escreva alguma coisa antes de salvar.")
        ok
    }) { addSpaced(field, 0) }
}
