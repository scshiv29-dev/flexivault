package com.shivamchaudhary.flexiauth.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Shared components; same look as components/ui in the React Native app.

// ---- Text and icons ----

@Composable
fun AppText(
    text: String, type: Type = Type.Body, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    size: TextUnit = TextUnit.Unspecified, lineHeight: TextUnit = TextUnit.Unspecified,
    align: TextAlign = TextAlign.Unspecified, maxLines: Int = Int.MAX_VALUE, override: TextStyle? = null,
) {
    val palette = LocalPalette.current
    val base = TextStyle(
        color = if (color != Color.Unspecified) color else if (type.muted) palette.textMuted else palette.text,
        fontSize = size, lineHeight = lineHeight, textAlign = align,
    )
    BasicText(if (type.upper) text.uppercase() else text, modifier,
        type.style.merge(base).merge(override), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Icon(name: String, size: Dp, color: Color, modifier: Modifier = Modifier) {
    // Icons keep their size when the user enlarges text.
    val sp = with(LocalDensity.current) { size.toSp() }
    val glyph = remember(name) { String(Character.toChars(FEATHER.getValue(name))) }
    Box(modifier.size(size).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        BasicText(glyph, style = TextStyle(fontFamily = FeatherFont, fontSize = sp, lineHeight = sp, color = color),
            softWrap = false, overflow = TextOverflow.Visible)
    }
}

@Composable
fun IconTile(icon: String, seed: String, size: Dp = 46.dp, background: Color? = null, color: Color? = null) {
    val (tile, ink) = LocalPalette.current.tiles[remember(seed) { seed.fold(0) { hash, char -> (hash * 31 + char.code) % 9973 } % 8 }]
    Box(Modifier.size(size).background(background ?: tile, RoundedCornerShape(size * .32f)), contentAlignment = Alignment.Center) {
        Icon(icon, size * .44f, color ?: ink)
    }
}

@Composable
fun BrandMark(size: Dp) {
    val palette = LocalPalette.current
    Canvas(Modifier.size(size)) {
        val side = this.size.width
        drawRoundRect(palette.accent, cornerRadius = androidx.compose.ui.geometry.CornerRadius(side * .31f))
        val stroke = maxOf(1.5.dp.toPx(), side * .075f)
        drawCircle(palette.accentInk, side * .28f - stroke / 2, style = Stroke(stroke))
        drawCircle(palette.accentInk, side * .075f)
        drawRoundRect(palette.accentInk, Offset(side * .4625f, side * .58f), Size(side * .075f, side * .22f),
            androidx.compose.ui.geometry.CornerRadius(side))
    }
}

// ---- Touch ----

/** Dims while pressed, like the rest of the app, instead of a ripple. */
@Composable
fun Modifier.press(
    enabled: Boolean = true, role: Role = Role.Button, label: String? = null, dim: Float = .65f, onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    return graphicsLayer { alpha = if (pressed) dim else 1f }
        .clickable(source, null, enabled, role = role, onClick = onClick)
        .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })
}

/** Reads as on or off to a screen reader. */
fun Modifier.checked(on: Boolean) = semantics { toggleableState = ToggleableState(on) }
fun Modifier.chosen(on: Boolean) = semantics { selected = on }
fun Modifier.dimmed(on: Boolean) = alpha(if (on) .45f else 1f)

enum class Tone { Primary, Secondary, Ghost, Soft, Danger }

@Composable
fun Button(
    label: String, modifier: Modifier = Modifier.fillMaxWidth(), tone: Tone = Tone.Primary, icon: String? = null,
    loading: Boolean = false, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val view = LocalView.current
    val (background, border, ink) = when (tone) {
        Tone.Primary -> Triple(palette.accent, palette.accent, palette.accentInk)
        Tone.Secondary -> Triple(palette.card, palette.borderStrong, palette.text)
        Tone.Ghost -> Triple(Color.Transparent, Color.Transparent, palette.textMuted)
        Tone.Soft -> Triple(palette.accentSoft, Color.Transparent, palette.accent)
        Tone.Danger -> Triple(palette.dangerSoft, Color.Transparent, palette.danger)
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .97f else 1f, label = "press")
    val active = enabled && !loading
    val shape = RoundedCornerShape(if (small) 14.dp else 20.dp)
    Box(
        modifier.scale(scale).alpha(if (!active) .5f else if (pressed) .9f else 1f)
            .heightIn(min = if (small) 42.dp else 54.dp).clip(shape).background(background).border(1.dp, border, shape)
            .clickable(source, null, active, role = Role.Button) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
            .then(if (loading) Modifier.semantics { contentDescription = "$label, loading" } else Modifier)
            .padding(horizontal = if (small) 14.dp else 20.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.alpha(if (loading) 0f else 1f), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            if (icon != null) Icon(icon, 17.dp, ink)
            AppText(label, Type.Button, Modifier.weight(1f, fill = false), color = ink, align = TextAlign.Center)
        }
        if (loading) Spinner(ink)
    }
}

/** Buttons side by side; they move to a new line rather than split a word when text is large. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), content = content)

@Composable
fun Spinner(color: Color, size: Dp = 20.dp) {
    val turn by rememberInfiniteTransition("spin").animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), "turn")
    Canvas(Modifier.size(size)) {
        drawArc(color, turn, 270f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round), size = this.size)
    }
}

@Composable
fun IconButton(
    icon: String, label: String, size: Dp = 40.dp, iconSize: Dp = 18.dp, color: Color = LocalPalette.current.text,
    background: Color = LocalPalette.current.cardAlt, onClick: () -> Unit,
) = Box(Modifier.press(label = label, onClick = onClick).size(size).background(background, CircleShape),
    contentAlignment = Alignment.Center) { Icon(icon, iconSize, color) }

/** A bare icon with a comfortable touch area. */
@Composable
fun SmallIcon(icon: String, label: String, size: Dp = 16.dp, color: Color = LocalPalette.current.textMuted, onClick: () -> Unit) =
    Box(Modifier.press(label = label, onClick = onClick).size(36.dp), contentAlignment = Alignment.Center) { Icon(icon, size, color) }

@Composable
fun LinkButton(label: String, icon: String? = null, color: Color = LocalPalette.current.accent, onClick: () -> Unit) =
    Row(Modifier.press(onClick = onClick).padding(vertical = 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        AppText(label, Type.Strong, Modifier.weight(1f, fill = false), color)
        if (icon != null) Icon(icon, 15.dp, color)
    }

@Composable
fun Toggle(value: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Box(modifier.size(46.dp, 27.dp).background(if (value) palette.accent else palette.cardStrong, CircleShape).padding(3.dp),
        contentAlignment = if (value) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(21.dp).background(if (value) palette.accentInk else palette.textFaint, CircleShape))
    }
}

// ---- Fields ----

enum class Keys(val options: KeyboardOptions) {
    Plain(KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false)),
    Words(KeyboardOptions(KeyboardCapitalization.Words)),
    Sentences(KeyboardOptions(KeyboardCapitalization.Sentences)),
    Capitals(KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false)),
    Url(KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)),
    Email(KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email)),
    Number(KeyboardOptions(keyboardType = KeyboardType.Number)),
    Phone(KeyboardOptions(keyboardType = KeyboardType.Phone)),
}

@Composable
fun Field(
    label: String?, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    secure: Boolean = false, error: String? = null, hint: String? = null, icon: String? = null, keys: Keys = Keys.Plain,
    multiline: Boolean = false, minHeight: Dp = if (multiline) 132.dp else 52.dp, mono: Boolean = false, autoFocus: Boolean = false,
    maxLength: Int = Int.MAX_VALUE, onDone: (() -> Unit)? = null, right: (@Composable () -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: IllegalStateException) { } }
    val shape = RoundedCornerShape(14.dp)
    Column(modifier) {
        if (label != null) AppText(label, Type.Label, Modifier.padding(start = 2.dp, bottom = 7.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).background(palette.cardAlt, shape)
                .border(1.dp, if (error != null) palette.danger else if (focused) palette.accent else palette.border, shape)
                .padding(horizontal = 14.dp, vertical = if (multiline) 14.dp else 4.dp),
            verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, 17.dp, if (focused) palette.accent else palette.textFaint,
                    Modifier.padding(top = if (multiline) 2.dp else 0.dp))
                Spacer(Modifier.size(10.dp))
            }
            val style = TextStyle(color = palette.text, fontFamily = if (mono) Mono else Sans, fontSize = 15.sp, lineHeight = 22.sp)
            BasicTextField(
                value, { onChange(if (multiline) it.take(maxLength) else it.replace("\n", "").take(maxLength)) },
                Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .semantics { if (label != null) contentDescription = label },
                textStyle = style, singleLine = !multiline, cursorBrush = SolidColor(palette.accent),
                visualTransformation = if (secure && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = (if (secure) KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Password) else keys.options)
                    .copy(imeAction = if (multiline) ImeAction.Default else if (onDone != null) ImeAction.Go else ImeAction.Next),
                keyboardActions = if (onDone != null) KeyboardActions(onGo = { onDone() }) else KeyboardActions.Default,
                decorationBox = { input ->
                    Box(contentAlignment = if (multiline) Alignment.TopStart else Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            BasicText(placeholder, Modifier.clearAndSetSemantics { }, style.copy(color = palette.textFaint),
                                maxLines = if (multiline) 3 else 1, overflow = TextOverflow.Ellipsis)
                        }
                        input()
                    }
                },
            )
            if (secure) SmallIcon(if (revealed) "eye-off" else "eye", if (revealed) "Hide value" else "Show value", 17.dp, palette.textFaint) { revealed = !revealed }
            if (right != null) Box(Modifier.padding(start = 10.dp)) { right() }
        }
        val message = error ?: hint
        if (message != null) {
            AppText(message, Type.Small, Modifier.padding(start = 2.dp, top = 6.dp), if (error != null) palette.danger else Color.Unspecified)
        }
    }
}

@Composable
fun SearchBar(value: String, placeholder: String = "Search your vault", onChange: (String) -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).background(palette.card, shape).border(1.dp, palette.border, shape)
        .padding(horizontal = 15.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon("search", 17.dp, palette.textFaint)
        val style = TextStyle(color = palette.text, fontFamily = Sans, fontSize = 15.sp)
        BasicTextField(value, onChange, Modifier.weight(1f).semantics { contentDescription = placeholder }, textStyle = style,
            singleLine = true, cursorBrush = SolidColor(palette.accent),
            keyboardOptions = Keys.Plain.options.copy(imeAction = ImeAction.Search), decorationBox = { input ->
                if (value.isEmpty()) BasicText(placeholder, Modifier.clearAndSetSemantics { }, style.copy(color = palette.textFaint))
                input()
            })
        if (value.isNotEmpty()) SmallIcon("x", "Clear search") { onChange("") }
    }
}

// ---- Containers ----

enum class CardTone { Card, Alt, Accent }

@Composable
fun Card(
    modifier: Modifier = Modifier, tone: CardTone = CardTone.Card, padding: Dp = 16.dp, vertical: Dp = padding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(26.dp)
    val background = when (tone) { CardTone.Card -> palette.card; CardTone.Alt -> palette.cardAlt; CardTone.Accent -> palette.accentSoft }
    Column(modifier.fillMaxWidth().shadow(if (palette.isDark) 0.dp else 1.dp, shape, ambientColor = Color(0xFF244035), spotColor = Color(0xFF244035))
        .clip(shape).background(background).border(1.dp, palette.border, shape).padding(horizontal = padding, vertical = vertical), content = content)
}

@Composable
fun Divider(inset: Dp = 0.dp, modifier: Modifier = Modifier) =
    Box(modifier.padding(start = inset).fillMaxWidth().height(1.dp).background(LocalPalette.current.border))

enum class Notice(val icon: String) { Info("info"), Warning("alert-triangle"), Danger("shield-off"), Success("check-circle") }

@Composable
fun Callout(body: String, tone: Notice = Notice.Info, title: String? = null, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val (ink, background) = when (tone) {
        Notice.Info -> palette.info to palette.infoSoft
        Notice.Warning -> palette.warning to palette.warningSoft
        Notice.Danger -> palette.danger to palette.dangerSoft
        Notice.Success -> palette.accent to palette.accentSoft
    }
    Row(modifier.fillMaxWidth().background(background, RoundedCornerShape(14.dp)).padding(14.dp), Arrangement.spacedBy(11.dp)) {
        Icon(tone.icon, 16.dp, ink, Modifier.offset(y = 2.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            if (title != null) AppText(title, Type.Strong, color = ink, size = 13.sp)
            AppText(body, Type.Small, color = ink.copy(alpha = .92f))
        }
    }
}

@Composable
fun PageHeader(
    title: String, eyebrow: String? = null, subtitle: String? = null, onBack: (() -> Unit)? = null,
    right: (@Composable RowScope.() -> Unit)? = null,
) = Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    if (onBack != null) IconButton("arrow-left", "Go back", onClick = onBack)
    Column(Modifier.weight(1f)) {
        if (eyebrow != null) AppText(eyebrow, Type.Caption, color = LocalPalette.current.accent)
        AppText(title, Type.DisplaySmall, maxLines = 1)
        if (subtitle != null) AppText(subtitle, Type.Small, Modifier.padding(top = 4.dp))
    }
    if (right != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = right)
}

@Composable
fun SectionHeader(title: String, action: String? = null, top: Dp = 26.dp, onAction: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(top = top, bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        AppText(title, Type.Caption, Modifier.weight(1f))
        if (action != null) AppText(action, Type.Label, Modifier.press(onClick = onAction), LocalPalette.current.accent)
    }

@Composable
fun EmptyState(icon: String, title: String, body: String, action: String? = null, compact: Boolean = false, onAction: () -> Unit = {}) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = if (compact) 32.dp else 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val shape = RoundedCornerShape(if (compact) 20.dp else 26.dp)
        Box(Modifier.size(if (compact) 56.dp else 72.dp).background(palette.accentFaint, shape).border(1.dp, palette.border, shape),
            contentAlignment = Alignment.Center) { Icon(icon, if (compact) 22.dp else 28.dp, palette.accent) }
        AppText(title, Type.H2, Modifier.padding(top = 18.dp), align = TextAlign.Center)
        AppText(body, Type.Small, Modifier.padding(top = 7.dp).widthIn(max = 280.dp), align = TextAlign.Center)
        if (action != null) Button(action, Modifier.padding(top = 20.dp), small = true, onClick = onAction)
    }
}

class Chip(val key: String, val label: String, val icon: String? = null, val count: Int? = null)

@Composable
fun ChipRow(options: List<Chip>, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), Arrangement.spacedBy(8.dp)) {
        for (chip in options) {
            val on = chip.key == value
            val ink = if (on) palette.accent else palette.textMuted
            Row(Modifier.press(dim = .75f) { onChange(chip.key) }.semantics { selected = on }.heightIn(min = 36.dp)
                .background(if (on) palette.accentSoft else palette.cardAlt, CircleShape)
                .border(1.dp, if (on) palette.accent else Color.Transparent, CircleShape).padding(horizontal = 13.dp),
                Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                if (chip.icon != null) Icon(chip.icon, 13.dp, ink)
                AppText(chip.label, Type.Label, color = ink)
                if (chip.count != null) {
                    Box(Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).background(if (on) palette.accent else palette.cardStrong, CircleShape)
                        .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                        AppText("${chip.count}", Type.Label, color = if (on) palette.accentInk else palette.textMuted, size = 10.sp, lineHeight = 12.sp)
                    }
                }
            }
        }
    }
}

/** A selectable row used in option sheets. */
@Composable
fun OptionRow(label: String, selected: Boolean, icon: String? = if (selected) "check" else null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(13.dp)
    Row(Modifier.press(dim = .7f, onClick = onClick).semantics { this.selected = selected }.fillMaxWidth().heightIn(min = 48.dp)
        .background(if (selected) palette.accentSoft else palette.card, shape)
        .border(1.dp, if (selected) palette.accent else palette.border, shape).padding(14.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically) {
        AppText(label, Type.Strong, Modifier.weight(1f), size = 14.sp)
        if (icon != null) Icon(icon, 17.dp, if (selected) palette.accent else palette.textFaint)
    }
}

@Composable
fun ProgressRing(size: Dp, stroke: Dp, progress: Float, color: Color, content: @Composable () -> Unit) {
    val track = LocalPalette.current.cardStrong
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            val area = Size(this.size.width - width, this.size.height - width)
            drawArc(track, 0f, 360f, false, Offset(width / 2, width / 2), area, style = Stroke(width))
            if (progress > 0) drawArc(color, -90f, 360 * progress.coerceIn(0f, 1f), false, Offset(width / 2, width / 2), area,
                style = Stroke(width, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
fun ScoreRing(score: Int, size: Dp, label: String? = null) {
    val palette = LocalPalette.current
    ProgressRing(size, 9.dp, score / 100f, if (score >= 80) palette.accent else if (score >= 55) palette.warning else palette.danger) {
        AppText("$score", Type.Display, size = (size.value * .34f).sp, lineHeight = (size.value * .38f).sp)
        if (label != null) AppText(label, Type.Caption, size = 9.sp)
    }
}

@Composable
fun StrengthBar(strength: com.shivamchaudhary.flexiauth.vault.Strength, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val color = if (strength.score >= 3) palette.accent else if (strength.score >= 2) palette.warning else palette.danger
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val filled = maxOf(1, Math.round(strength.fraction * 4))
            repeat(4) { Box(Modifier.weight(1f).height(4.dp).background(if (it < filled) color else palette.cardStrong, CircleShape)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), Arrangement.SpaceBetween) {
            AppText(strength.label, Type.Small, color = color, size = 12.sp)
            AppText("${Math.round(strength.fraction * 100)}%", Type.Small, size = 12.sp)
        }
    }
}

@Composable
fun Selectable(content: @Composable () -> Unit) = SelectionContainer(content = content)

// ---- Pages and sheets ----

/** Fades in once per visit. */
@Composable
fun Modifier.enter(): Modifier {
    var seen by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(280)); seen = true }
    return graphicsLayer { alpha = progress.value; translationY = (1 - progress.value) * 10.dp.toPx() }
}

@Composable
fun Screen(bottom: Dp = 48.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(LocalPalette.current.background).statusBarsPadding()
        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).enter()
        .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = bottom), content = content)
}

/** A page whose content may be long; rows are only built when visible. */
@Composable
fun ListScreen(content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().background(LocalPalette.current.background).statusBarsPadding().imePadding().enter(),
    rememberLazyListState(), PaddingValues(start = 22.dp, end = 22.dp, bottom = 130.dp), content = content)

@Composable
fun Sheet(
    open: Boolean, onClose: () -> Unit, title: String, subtitle: String? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    if (!open) return
    val palette = LocalPalette.current
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val shown = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(220)) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(palette.overlay)
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onClose))
            val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            Column(
                Modifier.statusBarsPadding().padding(top = 24.dp).fillMaxWidth().graphicsLayer { translationY = (1 - shown.value) * size.height }
                    .clip(shape).background(palette.backgroundAlt).border(1.dp, palette.border, shape)
                    .clickable(remember { MutableInteractionSource() }, null, enabled = false) { }
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 18.dp),
            ) {
                Box(Modifier.size(38.dp, 4.dp).background(palette.borderStrong, CircleShape).align(Alignment.CenterHorizontally))
                Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        AppText(title, Type.H2)
                        if (subtitle != null) AppText(subtitle, Type.Small, Modifier.padding(top = 4.dp))
                    }
                    IconButton("x", "Close", 34.dp, onClick = onClose)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
                if (footer != null) Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp), content = footer)
            }
        }
    }
}

// ---- Running work ----

/** One user action at a time, with its progress and error. */
class Work(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    fun run(onError: ((Exception) -> Unit)? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (caught: Exception) {
                if (onError != null) onError(caught) else error = caught.reason
            } finally {
                busy = false
            }
        }
    }
}

val Exception.reason: String get() = message?.takeIf(String::isNotBlank) ?: "Something went wrong. Try again."

@Composable
fun rememberWork(): Work { val scope = rememberCoroutineScope(); return remember { Work(scope) } }
