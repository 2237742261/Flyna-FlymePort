package io.github.mangi.flyna.ui.screen.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.R
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.framework.FrameworkConnectionIssue
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.framework.FrameworkConnectionStatus
import io.github.mangi.flyna.ui.component.GlassDialogTextButton
import io.github.mangi.flyna.ui.component.LocalPageBackdrop
import io.github.mangi.flyna.ui.theme.ActionPalette
import io.github.mangi.flyna.ui.theme.ModuleRunState
import io.github.mangi.flyna.ui.theme.StatusColors
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.ChevronForward
import top.yukonga.miuix.kmp.icon.glass.Error
import top.yukonga.miuix.kmp.icon.glass.Remove
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.statusSection(
    state: FrameworkConnectionState,
    onToggleModule: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
) {
    item(key = "home_status") {
        StatusSectionContent(
            state = state,
            onToggleModule = onToggleModule,
            onRequestScopes = onRequestScopes,
            onCornerSidesChange = onCornerSidesChange,
            onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
        )
    }
}

@Composable
internal fun StatusSectionContent(
    state: FrameworkConnectionState,
    onToggleModule: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    horizontalPadding: PaddingValues = LocalHomeCardHorizontalPadding.current,
) {
    val runState = when {
        state.status != FrameworkConnectionStatus.Connected || state.missingScopes.isNotEmpty() ->
            ModuleRunState.Warning
        state.settings.enabled -> ModuleRunState.Running
        else -> ModuleRunState.Stopped
    }
    val statusTint = StatusColors.runState(runState)
    val statusContainer = StatusColors.runStateContainer(runState)

    var showCornerSideDialog by remember { mutableStateOf(false) }
    var showOutsideTapDialog by remember { mutableStateOf(false) }

    val cornerSideKey = when {
        state.settings.leftCornerEnabled && !state.settings.rightCornerEnabled -> SIDE_LEFT
        !state.settings.leftCornerEnabled && state.settings.rightCornerEnabled -> SIDE_RIGHT
        else -> SIDE_BOTH
    }
    val cornerSideLabel = when (cornerSideKey) {
        SIDE_LEFT -> stringResource(R.string.corner_trigger_side_left_short)
        SIDE_RIGHT -> stringResource(R.string.corner_trigger_side_right_short)
        else -> stringResource(R.string.corner_trigger_side_both_short)
    }
    val outsideTapLabel = when (state.settings.outsideTapCloseMode) {
        OutsideTapCloseMode.Disabled -> stringResource(R.string.outside_tap_mode_disabled_short)
        OutsideTapCloseMode.SingleTap -> stringResource(R.string.outside_tap_mode_single_short)
        OutsideTapCloseMode.DoubleTap -> stringResource(R.string.outside_tap_mode_double_short)
        OutsideTapCloseMode.BottomTap -> stringResource(R.string.outside_tap_mode_bottom_short)
    }

    val statusTitle = when {
        state.status == FrameworkConnectionStatus.Waiting -> stringResource(R.string.home_status_waiting)
        state.status == FrameworkConnectionStatus.Incompatible || state.status == FrameworkConnectionStatus.Error ->
            stringResource(R.string.home_status_error)
        state.missingScopes.isNotEmpty() -> stringResource(R.string.home_status_scope_missing)
        state.settings.enabled -> stringResource(R.string.home_status_running)
        else -> stringResource(R.string.home_status_stopped)
    }
    val frameworkMeta = when (state.status) {
        FrameworkConnectionStatus.Waiting -> stringResource(R.string.home_waiting_short)
        FrameworkConnectionStatus.Connected ->
            if (state.missingScopes.isNotEmpty()) {
                stringResource(R.string.home_scope_missing_short, state.missingScopes.size)
            } else {
                val unknown = stringResource(R.string.framework_unknown_value)
                stringResource(
                    R.string.home_framework_summary,
                    state.frameworkName ?: unknown,
                    state.apiVersion?.toString() ?: unknown,
                )
            }
        FrameworkConnectionStatus.Incompatible,
        FrameworkConnectionStatus.Error,
        -> stringResource(state.issue.shortReasonRes())
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontalPadding)
            .padding(top = 12.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧状态大卡
            Card(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                colors = CardDefaults.defaultColors(color = statusContainer),
            ) {
                val watermarkIcon = when (runState) {
                    ModuleRunState.Running -> CheckCircleOutlineIcon
                    ModuleRunState.Warning -> MiuixIcons.Glass.Error
                    ModuleRunState.Stopped -> MiuixIcons.Glass.Remove
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .offset(30.dp, 36.dp),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        Icon(
                            modifier = Modifier.size(136.dp),
                            imageVector = watermarkIcon,
                            tint = statusTint,
                            contentDescription = null,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        Text(
                            text = statusTitle,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                        Text(
                            text = frameworkMeta,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 右侧双快捷配置卡
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                QuickSettingCard(
                    label = stringResource(R.string.corner_trigger_side_title),
                    value = cornerSideLabel,
                    enabled = state.canChangeSettings,
                    holdDown = showCornerSideDialog,
                    onClick = { showCornerSideDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
                Spacer(Modifier.height(12.dp))
                QuickSettingCard(
                    label = stringResource(R.string.outside_tap_close_title),
                    value = outsideTapLabel,
                    enabled = state.canChangeSettings,
                    holdDown = showOutsideTapDialog,
                    onClick = { showOutsideTapDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }

        // 主操作按钮
        when {
            state.canRequestScope -> {
                Button(
                    onClick = onRequestScopes,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(R.string.home_request_scope_action),
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            !state.canChangeSettings -> {
                val disabledLabel = when {
                    state.isRequestingScope -> stringResource(R.string.scope_requesting)
                    state.status == FrameworkConnectionStatus.Waiting -> stringResource(R.string.home_waiting_short)
                    else -> statusTitle
                }
                Button(
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = disabledLabel,
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            state.settings.enabled -> {
                Button(
                    onClick = { onToggleModule(false) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = StatusColors.stopButtonPalette().asButtonColors(),
                ) {
                    Text(
                        text = stringResource(R.string.home_disable_action),
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> {
                Button(
                    onClick = { onToggleModule(true) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(R.string.home_enable_action),
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    val cornerSideOptions = listOf(
        SIDE_BOTH to stringResource(R.string.corner_trigger_side_both),
        SIDE_LEFT to stringResource(R.string.corner_trigger_side_left),
        SIDE_RIGHT to stringResource(R.string.corner_trigger_side_right),
    )
    OptionSelectDialog(
        show = showCornerSideDialog,
        title = stringResource(R.string.home_switch_corner_side),
        options = cornerSideOptions,
        current = cornerSideKey,
        onSelect = { selected ->
            when (selected) {
                SIDE_LEFT -> onCornerSidesChange(true, false)
                SIDE_RIGHT -> onCornerSidesChange(false, true)
                else -> onCornerSidesChange(true, true)
            }
        },
        onDismiss = { showCornerSideDialog = false },
    )

    val outsideTapOptions = listOf(
        OutsideTapCloseMode.SingleTap.name to stringResource(R.string.outside_tap_mode_single),
        OutsideTapCloseMode.DoubleTap.name to stringResource(R.string.outside_tap_mode_double),
        OutsideTapCloseMode.BottomTap.name to stringResource(R.string.outside_tap_mode_bottom),
        OutsideTapCloseMode.Disabled.name to stringResource(R.string.outside_tap_mode_disabled),
    )
    OptionSelectDialog(
        show = showOutsideTapDialog,
        title = stringResource(R.string.home_switch_outside_tap),
        options = outsideTapOptions,
        current = state.settings.outsideTapCloseMode.name,
        onSelect = { selected ->
            OutsideTapCloseMode.entries
                .firstOrNull { it.name == selected }
                ?.let(onOutsideTapCloseModeChange)
        },
        onDismiss = { showOutsideTapDialog = false },
    )
}

@Composable
private fun QuickSettingCard(
    label: String,
    value: String,
    enabled: Boolean,
    holdDown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onClick = if (enabled) onClick else null,
        showIndication = enabled,
        holdDownState = holdDown,
        pressFeedbackType = if (enabled) PressFeedbackType.Sink else PressFeedbackType.None,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (enabled) {
                Icon(
                    imageVector = MiuixIcons.Glass.ChevronForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.6f),
                )
            }
        }
    }
}

@Composable
private fun OptionSelectDialog(
    show: Boolean,
    title: String,
    options: List<Pair<String, String>>,
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentOnSelect by rememberUpdatedState(onSelect)
    GlassDialog(
        show = show,
        backdrop = LocalPageBackdrop.current,
        title = title,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.heightIn(max = 500.dp)) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEach { (value, label) ->
                    RadioButtonPreference(
                        title = label,
                        selected = value == current,
                        radioButtonLocation = RadioButtonLocation.End,
                        onClick = {
                            if (value != current) currentOnSelect(value)
                            onDismiss()
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassDialogTextButton(
                text = stringResource(R.string.cancel_action),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
        }
    }
}

private fun ActionPalette.asButtonColors(): ButtonColors = ButtonColors(
    color = container,
    disabledColor = container.copy(alpha = 0.5f),
    contentColor = content,
    disabledContentColor = content.copy(alpha = 0.5f),
)

@StringRes
private fun FrameworkConnectionIssue?.shortReasonRes(): Int = when (this) {
    FrameworkConnectionIssue.ServiceApiTooOld -> R.string.framework_api_too_old_summary
    FrameworkConnectionIssue.RemoteCapabilityMissing -> R.string.framework_remote_missing_summary
    FrameworkConnectionIssue.SystemCapabilityMissing -> R.string.framework_system_missing_summary
    FrameworkConnectionIssue.MultipleServices -> R.string.framework_multiple_services_summary
    FrameworkConnectionIssue.WriteFailed -> R.string.framework_write_failed_summary
    else -> R.string.framework_connection_failed_summary
}

private val CheckCircleOutlineIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(
        name = "CheckCircleOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 2f)
        curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
        reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
        reflectiveCurveToRelative(10f, -4.48f, 10f, -10f)
        reflectiveCurveTo(17.52f, 2f, 12f, 2f)
        close()
        moveTo(12f, 20f)
        curveToRelative(-4.41f, 0f, -8f, -3.59f, -8f, -8f)
        reflectiveCurveToRelative(3.59f, -8f, 8f, -8f)
        reflectiveCurveToRelative(8f, 3.59f, 8f, 8f)
        reflectiveCurveToRelative(-3.59f, 8f, -8f, 8f)
        close()
        moveTo(15.88f, 8.29f)
        lineTo(10f, 14.17f)
        lineToRelative(-1.88f, -1.88f)
        curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0f)
        curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
        lineToRelative(2.59f, 2.59f)
        curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
        lineToRelative(6.59f, -6.59f)
        curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0f, -1.41f)
        curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.42f, 0f)
        close()
    }.build()
}

private const val SIDE_BOTH = "both"
private const val SIDE_LEFT = "left"
private const val SIDE_RIGHT = "right"
