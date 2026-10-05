package com.tubelimiter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import com.tubelimiter.app.R
import com.tubelimiter.app.permission.AppPermission
import com.tubelimiter.app.ui.components.CollapsingTopBar
import com.tubelimiter.app.ui.components.HelperText
import com.tubelimiter.app.ui.components.ScreenColumn
import com.tubelimiter.app.ui.components.SectionCard
import com.tubelimiter.app.ui.components.StatusPill
import com.tubelimiter.app.ui.components.StatusTone
import com.tubelimiter.app.ui.preview.S24Previews
import com.tubelimiter.app.ui.theme.AppTheme
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.ui.theme.TubeLimiterTheme

/** Resource ids rather than text, so a card can be described without a Context in hand. */
private data class PermissionCopy(val titleRes: Int, val rationaleRes: Int, val actionRes: Int)

private fun copyFor(permission: AppPermission): PermissionCopy = when (permission) {
    AppPermission.USAGE_ACCESS -> PermissionCopy(
        titleRes = R.string.permission_usage_access_title,
        rationaleRes = R.string.permission_usage_access_rationale,
        actionRes = R.string.onboarding_action_open_settings,
    )

    AppPermission.OVERLAY -> PermissionCopy(
        titleRes = R.string.permission_overlay_title,
        rationaleRes = R.string.permission_overlay_rationale,
        actionRes = R.string.onboarding_action_open_settings,
    )

    AppPermission.BATTERY_UNRESTRICTED -> PermissionCopy(
        titleRes = R.string.permission_battery_title,
        rationaleRes = R.string.permission_battery_rationale,
        actionRes = R.string.onboarding_action_request,
    )

    AppPermission.NOTIFICATIONS -> PermissionCopy(
        titleRes = R.string.permission_notifications_title,
        rationaleRes = R.string.permission_notifications_rationale,
        actionRes = R.string.onboarding_action_request,
    )
}

/**
 * Permissions are granted strictly in order, so only one can be asked for at a time. That one
 * action lives in a bar pinned to the bottom of the screen (thumb reach), and the card it
 * belongs to is outlined as the next step; the other cards are status only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    required: List<AppPermission>,
    granted: Map<AppPermission, Boolean>,
    onRequest: (AppPermission) -> Unit,
    modifier: Modifier = Modifier,
    /** 권한이 다 채워진 채로 이 화면에 들어온 경우에만 주는 "나가기". 최초 설치 흐름에서는
     * 돌아갈 곳이 없으므로 null이다. */
    onDone: (() -> Unit)? = null,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val firstMissing = required.firstOrNull { granted[it] != true }
    val grantedCount = required.count { granted[it] == true }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { CollapsingTopBar(stringResource(R.string.onboarding_title), scrollBehavior) },
        bottomBar = {
            if (firstMissing != null || onDone != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.screenGutter, vertical = Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (firstMissing != null) {
                            Button(
                                onClick = { onRequest(firstMissing) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Sizes.buttonHeight),
                            ) { Text(stringResource(copyFor(firstMissing).actionRes)) }
                        }
                        if (onDone != null) {
                            OutlinedButton(
                                onClick = onDone,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Sizes.buttonHeight),
                            ) { Text(stringResource(R.string.onboarding_action_done)) }
                        }
                    }
                }
            }
        },
    ) { padding ->
        ScreenColumn(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            Text(
                text = stringResource(R.string.onboarding_intro),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LinearProgressIndicator(
                    progress = { if (required.isEmpty()) 1f else grantedCount.toFloat() / required.size },
                    modifier = Modifier
                        .weight(1f)
                        .height(Sizes.progressTrack),
                )
                Text(
                    text = stringResource(R.string.onboarding_progress, grantedCount, required.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            required.forEach { permission ->
                PermissionCard(
                    permission = permission,
                    isGranted = granted[permission] == true,
                    isNext = permission == firstMissing,
                )
            }

            CoverageNoteCard()
        }
    }
}

/**
 * 이 앱이 **못 막는 것**을 권한 카드와 같은 화면에 적는다 (documents/QA_REVIEW.md §1.8).
 *
 * 폰 브라우저로 `m.youtube.com`을 여는 건 원천적으로 막을 수 없다 — 이유는
 * [com.tubelimiter.app.usage.watchedPackages] 주석에 있다. 이걸 안 적으면 사용자는 "네 개나
 * 허용했으니 다 막히겠지"라고 읽고, 어느 날 브라우저로 유튜브를 보다가 앱 전체를 불신하게 된다.
 * 겁주지 않고 사실만 적는 건 신뢰를 잃는 게 아니라 얻는 쪽이다(§1.1과 같은 논지).
 */
@Composable
private fun CoverageNoteCard() {
    SectionCard(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.onboarding_coverage_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        HelperText(stringResource(R.string.onboarding_coverage_apps))
        HelperText(stringResource(R.string.onboarding_coverage_browser))
    }
}

@Composable
private fun PermissionCard(
    permission: AppPermission,
    isGranted: Boolean,
    isNext: Boolean,
) {
    val copy = copyFor(permission)
    val status = AppTheme.statusColors
    SectionCard(
        border = if (isNext) BorderStroke(Sizes.nextStepBorder, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decorative: the pill next to it states the same thing in words.
            Icon(
                painterResource(if (isGranted) R.drawable.ic_check_circle else R.drawable.ic_radio_unchecked),
                contentDescription = null,
                tint = when {
                    isGranted -> status.success
                    isNext -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = stringResource(copy.titleRes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                text = stringResource(
                    when {
                        isGranted -> R.string.onboarding_status_granted
                        isNext -> R.string.onboarding_status_next
                        else -> R.string.onboarding_status_missing
                    },
                ),
                tone = when {
                    isGranted -> StatusTone.POSITIVE
                    isNext -> StatusTone.WARNING
                    else -> StatusTone.NEUTRAL
                },
            )
        }
        HelperText(stringResource(copy.rationaleRes))
    }
}

@S24Previews
@Composable
private fun OnboardingScreenPreview() {
    TubeLimiterTheme {
        OnboardingScreen(
            required = AppPermission.entries.toList(),
            granted = mapOf(AppPermission.USAGE_ACCESS to true),
            onRequest = {},
        )
    }
}
