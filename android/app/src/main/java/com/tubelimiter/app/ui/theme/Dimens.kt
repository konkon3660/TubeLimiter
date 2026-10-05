package com.tubelimiter.app.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The spacing scale every screen draws from, on a 4dp grid. Screens name a step from here
 * instead of typing a number, so a gap means the same thing everywhere (the old screens mixed
 * 2/4/6/10/12/16/20/24dp with no pattern).
 */
object Spacing {
    val none = 0.dp
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp

    /** Left/right page margin at compact width (a phone held upright). */
    val screenGutter = lg

    /** Between two cards on a page. */
    val cardGap = md

    /** Inside a card, between its edge and its content. */
    val cardPadding = xl

    /** Inside a card, between one block of content and the next. */
    val cardContent = md
}

/** Fixed sizes that are not spacing. */
object Sizes {
    /** Material's minimum touch target. Anything tappable is at least this tall. */
    val minTouch = 48.dp

    /** A list row with a title and a subtitle (One UI and Material both use 56dp+). */
    val listRowMin = 56.dp

    val iconSmall = 20.dp
    val buttonHeight = 52.dp

    val usageRing = 208.dp
    val usageRingStroke = 14.dp

    val chartHeight = 140.dp
    val hourlyChartHeight = 100.dp
    val chartBarGap = 4.dp
    val hourlyBarGap = 2.dp
    val chartBarRadius = 4.dp
    val chartReferenceDash = 4.dp
    val chartReferenceStroke = 1.dp

    val heatmapCellGap = 8.dp
    val heatmapEstimatedBorder = 1.5.dp
    val legendSwatch = 12.dp

    val progressTrack = 8.dp
    val buttonSpinnerStroke = 2.dp
    val nextStepBorder = 2.dp
}
