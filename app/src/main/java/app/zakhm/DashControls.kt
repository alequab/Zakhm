package app.zakhm

import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The text of everything that isn't an instrument's own number, so the same role looks the same on
 * every screen. No letter spacing: Arabic letters must stay joined.
 */
internal object DashText {
    /** Captions around the instruments, and anything small read at a glance. */
    val Label = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp)

    /** Status, hints and controls. */
    val Body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

    /** A row's name. */
    val Item = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp)

    /** A page's title. */
    val Title = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)

    /** A reading beside the instruments, smaller than their own. */
    val Reading = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
}

internal val PanelShape = RoundedCornerShape(20.dp)

/** Buttons, choices and fields share one corner, so what can be pressed looks the same everywhere. */
internal val ControlShape = RoundedCornerShape(14.dp)
private val CONTROL_CORNER = 14.dp
private val CHOICE_INSET = 3.dp

/** Android's smallest touch target. */
internal val TouchTarget = 48.dp

internal const val ICON_WELL_ALPHA = 0.14f
private const val DISABLED_ALPHA = 0.45f
private const val CHOICE_MOVE_MS = 180

/** What an instrument or a group stands on. It has an edge only where its colour is too close to the background's. */
@Composable
internal fun Modifier.panel(): Modifier {
    val colors = LocalDash.current
    val filled = clip(PanelShape).background(colors.panel)
    return if (colors.panelNeedsEdge) filled.border(1.dp, colors.panelEdge, PanelShape) else filled
}

internal enum class ButtonKind { PRIMARY, NORMAL, DANGER }

/** A button: filled in the theme colour for the one thing a screen is for, quiet otherwise. */
@Composable
internal fun DashButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.NORMAL,
    icon: DashIcon? = null,
    enabled: Boolean = true,
    /** Something other than an icon before the words, such as the record dot. */
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDash.current
    val content = when (kind) {
        ButtonKind.PRIMARY -> colors.onAccent
        ButtonKind.NORMAL -> colors.primary
        ButtonKind.DANGER -> colors.alert
    }
    Row(
        modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(ControlShape)
            .background(if (kind == ButtonKind.PRIMARY) colors.accent else colors.control)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = TouchTarget)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { DashIconImage(it, content, Modifier.size(20.dp)) }
        leading?.invoke()
        Text(
            text,
            color = content,
            style = DashText.Body,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** An icon to press, always with its name for a screen reader. */
@Composable
internal fun DashIconButton(icon: DashIcon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Primary, enabled: Boolean = true) {
    Box(
        modifier
            .size(TouchTarget)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { DashIconImage(icon, tint) }
}

/** A few choices side by side, of which one is on. The mark slides to the one just picked. */
@Composable
internal fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDash.current
    val at = options.indexOfFirst { it.first == selected }
    val place by animateFloatAsState(at.coerceAtLeast(0).toFloat(), tween(CHOICE_MOVE_MS, easing = FastOutSlowInEasing), label = "choice")
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(ControlShape)
            .background(colors.control)
            .drawBehind {
                if (at < 0) return@drawBehind
                val inset = CHOICE_INSET.toPx()
                val width = size.width / options.size
                val left = if (mirrored) size.width - (place + 1) * width else place * width
                drawRoundRect(
                    colors.accent,
                    Offset(left + inset, inset),
                    Size(width - 2 * inset, size.height - 2 * inset),
                    CornerRadius((CONTROL_CORNER - CHOICE_INSET).toPx()),
                )
            }
            .selectableGroup(),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(on, role = Role.RadioButton) { onSelect(value) }
                    .heightIn(min = TouchTarget)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) colors.onAccent else colors.primary,
                    style = DashText.Body,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One line of a list to pick from, such as a car or an adapter. */
@Composable
internal fun PickRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    val colors = LocalDash.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(if (selected) colors.accent.copy(alpha = ICON_WELL_ALPHA) else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 2.dp.toPx()
            drawCircle(if (selected) colors.accent else colors.secondary, size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            if (selected) drawCircle(colors.accent, size.minDimension * 0.27f)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.primary, style = DashText.Item, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, color = colors.secondary, style = DashText.Body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** A page's name at its top, with the way back. */
@Composable
internal fun PageBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        DashIconButton(DashIcon.BACK, stringResource(R.string.back), onBack)
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            color = Primary,
            style = DashText.Title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

/**
 * One part of a page: a small title, a panel holding its controls, and a short hint under
 * the panel. Every page is made of these, so they all read the same way.
 */
@Composable
internal fun Section(@StringRes title: Int? = null, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        title?.let {
            Text(
                stringResource(it),
                color = Secondary,
                style = DashText.Body,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp).semantics { heading() },
            )
        }
        Column(Modifier.fillMaxWidth().panel().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        hint?.let { Text(it, color = Secondary, style = DashText.Body, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)) }
    }
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Secondary, style = DashText.Body)
}

/** A coloured dot that says how something is doing, always with words beside it. */
@Composable
internal fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(color, CircleShape))
}

/** One of the main controls under the instruments: an icon with its name, big enough to hit in a moving car. */
@Composable
internal fun DockButton(label: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Primary, labelColor: Color = Secondary, icon: @Composable () -> Unit) {
    Column(
        modifier
            .clip(ControlShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = 56.dp)
            .widthIn(min = TouchTarget)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Text(label, color = if (color == Primary) labelColor else color, style = DashText.Label, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
