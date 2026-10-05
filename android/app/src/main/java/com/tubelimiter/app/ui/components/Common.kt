package com.tubelimiter.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.tubelimiter.app.ui.theme.AppTheme
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing

/** From this system font scale up, side-by-side pairs stack (see [TwoUp]). */
private const val STACK_FONT_SCALE = 1.5f

/**
 * Two equal-width items side by side, or one above the other once the system font is scaled
 * up past [STACK_FONT_SCALE] — at that size a half-width column breaks words mid-way
 * ("Emergenc / y") and squeezes text-field labels onto two lines. Each slot gets the modifier
 * that sizes it for the current arrangement.
 */
@Composable
fun TwoUp(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    equalHeight: Boolean = false,
) {
    if (LocalDensity.current.fontScale >= STACK_FONT_SCALE) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .then(if (equalHeight) Modifier.height(IntrinsicSize.Min) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            val slot = Modifier
                .weight(1f)
                .then(if (equalHeight) Modifier.fillMaxHeight() else Modifier)
            first(slot)
            second(slot)
        }
    }
}

/**
 * One UI-style collapsing title: large while the page sits at the top (the "viewing area"),
 * shrinking to a normal bar once the content scrolls under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollapsingTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    navigationIcon: @Composable () -> Unit = {},
) {
    LargeTopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = navigationIcon,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/**
 * The scrolling page every screen sits in: 16dp side gutter, 12dp between cards, and room for
 * the keyboard. [modifier] is expected to carry the Scaffold padding with those insets already
 * consumed, so [imePadding] only adds what the keyboard covers beyond the bottom bar.
 */
@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screenGutter, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        content = content,
    )
}

@Composable
fun sectionCardColors(): CardColors = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor = MaterialTheme.colorScheme.onSurface,
)

@Composable
fun dangerCardColors(): CardColors = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
)

/** A white (dark: one step above black) rounded card with an optional heading. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    colors: CardColors = sectionCardColors(),
    border: BorderStroke? = null,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth(), colors = colors, shape = MaterialTheme.shapes.large, border = border) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.cardContent),
            horizontalAlignment = horizontalAlignment,
        ) {
            if (title != null) CardTitle(title)
            content()
        }
    }
}

@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.semantics { heading() },
    )
}

/** Explanatory copy under a heading: one step smaller and quieter than body text. */
@Composable
fun HelperText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
        modifier = modifier,
    )
}

/**
 * Title + optional subtitle + switch, where the **whole row** is the touch target (at least
 * 56dp tall) rather than just the 52x32dp switch, and reads to TalkBack as one switch.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.listRowMin)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) HelperText(subtitle)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

enum class StatusTone { POSITIVE, WARNING, NEUTRAL, CRITICAL }

@Composable
private fun StatusTone.colors(): Pair<Color, Color> {
    val status = AppTheme.statusColors
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        StatusTone.POSITIVE -> status.successContainer to status.onSuccessContainer
        StatusTone.WARNING -> status.warningContainer to status.onWarningContainer
        StatusTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        StatusTone.CRITICAL -> scheme.errorContainer to scheme.onErrorContainer
    }
}

/** Rounded status label. Wraps rather than truncates — some states are a full sentence. */
@Composable
fun StatusPill(text: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val (container, content) = tone.colors()
    Surface(modifier = modifier, color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
        )
    }
}

/**
 * A full-width notice with an icon and an optional action. The action is a real [TextButton],
 * so it keeps Material's 48dp touch target instead of the old label-sized one.
 */
@Composable
fun InlineBanner(
    message: String,
    @DrawableRes icon: Int,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (container, content) = tone.colors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.md, bottom = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decorative: the message itself says what is wrong.
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(Sizes.iconSmall))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = if (actionLabel == null) Spacing.md else Spacing.none),
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = content)
                }
            }
        }
    }
}

/**
 * A short, fixed set of mutually exclusive options (2-3) as one full-width segmented control:
 * every option visible at once, each segment sharing the width and keeping a 48dp target.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier.weight(1f),
                label = { Text(label(option)) },
            )
        }
    }
}

/**
 * Preset choices as Material filter chips that **wrap** onto the next line instead of
 * scrolling sideways, so no option is hidden off the edge of the card. [label] is composable
 * so a chip's text can come straight from a resource or a plural.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipGroup(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
            )
        }
    }
}
