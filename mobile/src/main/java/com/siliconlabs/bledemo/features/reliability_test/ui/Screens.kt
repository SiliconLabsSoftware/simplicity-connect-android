package com.siliconlabs.bledemo.features.reliability_test.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattService
import com.siliconlabs.bledemo.features.reliability_test.data.GattOperationChoice
import com.siliconlabs.bledemo.features.reliability_test.data.PayloadMode
import com.siliconlabs.bledemo.features.reliability_test.data.PhyOption
import com.siliconlabs.bledemo.features.reliability_test.data.ScannedDevice
import com.siliconlabs.bledemo.features.reliability_test.data.StopCondition
import com.siliconlabs.bledemo.features.reliability_test.data.TestCase
import com.siliconlabs.bledemo.features.reliability_test.data.TestResult
import com.siliconlabs.bledemo.features.reliability_test.data.TestRoundGroup
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import com.siliconlabs.bledemo.features.reliability_test.data.WriteMethod
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val TiRed = Color(0xFFCC0000)
private val TiBlue = Color(0xFF007C8C)
private val RssiGreen = Color(0xFF00B970) // Figma Label/Fail Label
private val SectionHeaderBg = Color(0xFF333333)
private val ReliabilityHeaderTitle = Color(0xFF333333)
private val ReliabilityHeaderSubtitle = Color(0xFF525252)
private val ReliabilityHeaderDivider = Color(0xFFC5C5C5)
private val ReliabilityHeaderShadow = Color(0x40000000)
private val DeviceCardShadow = Color(0x40000000) // #000000 @ 25%

private val ReliabilitySubHeader = Color(0xFF939393)
private val ReliabilityRedColor = Color(0xFFD91E1E)
private val ScreenContentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
private val DeviceCardShape = RoundedCornerShape(7.dp)

/** Figma steps card — Dialog : Configure Smart Lock style (radius 13). */
private val TestStepsCardShape = RoundedCornerShape(13.dp)

/** Figma Section Header / Configuration Title Bar */
private val ConfigurationToolbarHeight = 36.dp
private val ConfigurationToolbarIconSize = 20.dp
private val ConfigurationToolbarActionSize = 32.dp
private val FigmaFieldHeight = 48.dp

/** Half the label height: the label straddles the top border. */
private val OutlineLabelOverhang = 7.dp
private val OutlineLabelOffsetX = 10.dp
private val FigmaFieldMinWidth = 64.dp
private val FigmaFieldShape = RoundedCornerShape(2.dp)
private val FigmaFieldBorder = Color(0xFFC5C5C5)

private val GATTReliableDarkGreen = Color(0xFF057E81)
private val FigmaFieldContentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp)

private val FigmaDropdownIndicatorSize = 30.dp
private val RedButtonColors
    @Composable
    get() =
        ButtonDefaults.buttonColors(
            containerColor = TiRed,
            contentColor = Color.White,
            disabledContainerColor = TiRed.copy(alpha = 0.4f),
            disabledContentColor = Color.White.copy(alpha = 0.8f),
        )

private val RedCheckboxColors
    @Composable
    get() =
        CheckboxDefaults.colors(
            checkedColor = TiRed,
            checkmarkColor = Color.White,
            uncheckedColor = TiRed,
        )

/** Figma toggle: track 32×13, thumb larger than track (circle overhangs). */
private val FigmaSwitchTrackWidth = 32.dp
private val FigmaSwitchTrackHeight = 13.dp
private val FigmaSwitchThumbSize = 18.dp
private val FigmaSwitchUncheckedTrack = Color(0xFFD0D0D0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StressTestApp(
    vm: StressTestViewModel = viewModel(),
    onShowActivityLog: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { results ->
            val granted = results.values.all { it }
            if (granted) {
                vm.startDeviceScan()
            } else {
                Toast
                    .makeText(
                        context,
                        context.getString(R.string.reliability_test_permissions_required),
                        Toast.LENGTH_LONG,
                    ).show()
            }
        }

    val importConfigLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val error = vm.importConfigurationFromUri(context, uri)
            if (error == null) {
                Toast
                    .makeText(
                        context,
                        context.getString(R.string.reliability_test_config_imported),
                        Toast.LENGTH_SHORT,
                    ).show()
            } else {
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            }
        }

    fun ensurePermissionsAndScan(refreshOnly: Boolean = false) {
        val needed =
            buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(Manifest.permission.BLUETOOTH_SCAN)
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
        if (needed.isEmpty()) {
            if (refreshOnly) vm.refreshDeviceScan() else vm.startDeviceScan()
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    // Scan only on the device-select screen while resumed. Do not restart scan when
    // returning mid-session (configuration / test run) after a bottom-nav switch.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state.screen) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        if (vm.state.value.screen == AppScreen.DEVICE_SELECT) {
                            ensurePermissionsAndScan()
                        }
                    }

                    Lifecycle.Event.ON_PAUSE -> {
                        vm.stopDeviceScan()
                    }

                    else -> {
                        Unit
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.stopDeviceScan()
        }
    }

    val title =
        when (state.screen) {
            AppScreen.DEVICE_SELECT -> stringResource(R.string.reliability_test_select_devices)
            AppScreen.CONFIGURATION -> stringResource(R.string.reliability_test_configuration_title)
            AppScreen.TEST_RUN -> stringResource(R.string.reliability_test_run_title)
        }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            when (state.screen) {
                AppScreen.DEVICE_SELECT -> {
                    Unit
                }

                AppScreen.CONFIGURATION -> {
                    ConfigurationToolbar(
                        title = title,
                        onBack = vm::onConfigurationBack,
                        onImport = {
                            importConfigLauncher.launch(
                                arrayOf("application/json", "text/*", "*/*"),
                            )
                        },
                        onExport = {
                            val result = vm.exportConfigurationToDownloads(context)
                            result.fold(
                                onSuccess = { fileName ->
                                    Toast
                                        .makeText(
                                            context,
                                            context.getString(
                                                R.string.reliability_test_config_exported_to_downloads,
                                                fileName,
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                },
                                onFailure = {
                                    Toast
                                        .makeText(
                                            context,
                                            context.getString(
                                                R.string.reliability_test_config_export_failed,
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                },
                            )
                        },
                    )
                }

                AppScreen.TEST_RUN -> {
                    // Figma Section Header (#333333): back · centered title · share.
                    // Help/info lives on the activity "Test" toolbar (same as Configuration).
                    // Start/Stop is the FAB on TestRunScreen (same handlers).
                    TestRunToolbar(
                        title = title,
                        canGoBack = !state.isRunning,
                        showShare = state.logs.isNotEmpty(),
                        showActivityLog = state.activityLogSessionKey != null,
                        onBack = vm::onTestRunBack,
                        onShare = {
                            val uri = vm.exportLogs(context)
                            if (uri != null) {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        },
                                        context.getString(R.string.reliability_test_export_logs),
                                    ),
                                )
                            }
                        },
                        onShowActivityLog = onShowActivityLog,
                    )
                }
            }
        },
    ) { padding ->
        if (state.showDeviceMismatchDialog) {
            AlertDialog(
                onDismissRequest = { vm.dismissDeviceMismatchDialog() },
                title = { Text(stringResource(R.string.reliability_test_mismatch_title)) },
                text = {
                    Text(
                        stringResource(R.string.reliability_test_mismatch_message),
                        textAlign = TextAlign.Start,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { vm.dismissDeviceMismatchDialog() },
                        colors = RedButtonColors,
                    ) {
                        Text(stringResource(R.string.reliability_test_mismatch_back))
                    }
                },
            )
        }

        when (state.screen) {
            AppScreen.DEVICE_SELECT -> {
                DeviceSelectScreen(
                    state = state,
                    padding = padding,
                    onToggle = vm::toggleDeviceSelection,
                    onSearchQueryChange = vm::setDeviceNameQuery,
                    onContinue = vm::goToConfiguration,
                    onRescan = { ensurePermissionsAndScan(refreshOnly = true) },
                )
            }

            AppScreen.CONFIGURATION -> {
                ConfigurationScreen(
                    state = state,
                    padding = padding,
                    onChange = vm::update,
                    onCustomServiceSelected = vm::onCustomServiceSelected,
                    onCustomWriteCharSelected = vm::onCustomWriteCharSelected,
                    onCustomNotifyCharSelected = vm::onCustomNotifyCharSelected,
                    onContinue = vm::goToTestRun,
                    onBack = vm::onConfigurationBack,
                )
            }

            AppScreen.TEST_RUN -> {
                TestRunScreen(
                    state = state,
                    padding = padding,
                    onStartStop = if (state.isRunning) vm::stopTest else vm::startTest,
                    onToggleRound = vm::toggleRoundExpanded,
                    onBack = vm::onTestRunBack,
                )
            }
        }
    }
}

/**
 * Compact toolbar action — avoids Material IconButton 48dp min size in a 36dp bar.
 * Handlers are unchanged (back / import / export).
 */
@Composable
private fun ConfigurationToolbarIcon(
    onClick: () -> Unit,
    imageVector: Painter,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Icon(
        painter = imageVector,
        contentDescription = contentDescription,
        tint = Color.White,
        modifier =
            modifier
                .size(ConfigurationToolbarActionSize)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = LocalIndication.current,
                    onClick = onClick,
                ).padding(6.dp),
    )
}

/**
 * Figma Section Header for GATT Reliability Test:
 * #333333 · 36dp · back · centered title · share.
 * Start/Stop lives on the FAB (same handlers as before).
 */
@Composable
private fun TestRunToolbar(
    title: String,
    canGoBack: Boolean,
    showShare: Boolean,
    showActivityLog: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onShowActivityLog: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(ConfigurationToolbarHeight)
                .background(SectionHeaderBg)
                .padding(horizontal = 16.dp),
    ) {
        if (canGoBack) {
            ConfigurationToolbarIcon(
                onClick = onBack,
                imageVector = painterResource(R.drawable.matter_back),
                contentDescription = stringResource(R.string.reliability_test_back),
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        Text(
            text = title,
            modifier = Modifier.align(Alignment.Center),
            color = Color.White,
            fontWeight = FontWeight.Medium,
            fontSize = 17.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_medium)),
            maxLines = 1,
            textAlign = TextAlign.Center,
        )

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showActivityLog) {
                ConfigurationToolbarIcon(
                    onClick = onShowActivityLog,
                    imageVector = painterResource(R.drawable.redesign_ic_menu_device_services_logs),
                    contentDescription = stringResource(R.string.activity_log),
                )
            }
            if (showActivityLog && showShare) {
                Spacer(modifier = Modifier.width(14.dp))
            }
            if (showShare) {
                ConfigurationToolbarIcon(
                    onClick = onShare,
                    imageVector = painterResource(R.drawable.ic_share_white),
                    contentDescription = stringResource(R.string.reliability_test_export_logs),
                )
            }
        }
    }
}

/**
 * Figma Section Header — "Back w/ Title 2 Icons":
 * height 36, pad L/R 16, #333333, centered title.
 */
@Composable
private fun ConfigurationToolbar(
    title: String,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(ConfigurationToolbarHeight)
                .background(SectionHeaderBg)
                .padding(horizontal = 16.dp),
    ) {
        ConfigurationToolbarIcon(
            onClick = onBack,
            imageVector = painterResource(R.drawable.matter_back),
            contentDescription = stringResource(R.string.reliability_test_back),
            modifier = Modifier.align(Alignment.CenterStart),
        )

        Text(
            text = title,
            modifier = Modifier.align(Alignment.Center),
            color = Color.White,
            fontWeight = FontWeight.Medium,
            fontSize = 17.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_medium)),
            maxLines = 1,
        )

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConfigurationToolbarIcon(
                onClick = onExport,
                imageVector = painterResource(R.drawable.ic_file_upload),
                contentDescription = stringResource(R.string.reliability_test_import_config),
            )
            Spacer(modifier = Modifier.width(14.dp))
            ConfigurationToolbarIcon(
                onClick = onImport,
                imageVector = painterResource(R.drawable.ic_file_download),
                contentDescription = stringResource(R.string.reliability_test_export_config),
            )
        }
    }
}

@Composable
private fun ReliabilityNearbyHeader(isScanning: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 2.dp,
                shape = RectangleShape,
                spotColor = ReliabilityHeaderShadow,
                ambientColor = ReliabilityHeaderShadow,
            ).background(Color.White),
    ) {
        HorizontalDivider(thickness = 1.dp, color = ReliabilityHeaderDivider)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 18.dp, end = 14.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    stringResource(R.string.reliability_test_nearby_ble_devices),
                    color = ReliabilityHeaderSubtitle,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                )
                Text(
                    if (isScanning) {
                        stringResource(R.string.reliability_test_scanning)
                    } else {
                        stringResource(R.string.reliability_test_scan_stopped)
                    },
                    color = ReliabilitySubHeader,
                    fontSize = 12.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                    fontWeight = FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * Figma Reliability Header — white, pad 14/18, top #C5C5C5 divider,
 * shadow 0/2 blur 6 @ 25% black. Same status fields as before.
 */
@Composable
private fun TestRunReliabilityHeader(state: StressTestUiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 2.dp,
                shape = RectangleShape,
                spotColor = ReliabilityHeaderShadow,
                ambientColor = ReliabilityHeaderShadow,
            ).background(Color.White),
    ) {
        HorizontalDivider(thickness = 1.dp, color = ReliabilityHeaderDivider)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 18.dp, end = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.reliability_test_run_title),
                color = ReliabilityHeaderSubtitle,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
            )
            if (state.currentDevice.isNotBlank()) {
                Text(
                    stringResource(
                        R.string.reliability_test_running_device,
                        state.currentDevice,
                        state.deviceIndex,
                        state.deviceCount,
                    ),
                    color = ReliabilityHeaderSubtitle,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                )
                Text(
                    stringResource(
                        R.string.reliability_test_main_loop_progress,
                        state.mainLoop,
                        state.mainLoopTotal,
                    ),
                    color = ReliabilityHeaderSubtitle,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                )
            }
            Text(
                stringResource(R.string.reliability_test_status, state.status),
                color = GATTReliableDarkGreen,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                fontFamily = FontFamily(Font(R.font.stolzl_regular)),
            )
            // Idle only: hide once a run starts (Running/Main loop replace this).
            if (state.currentDevice.isBlank() && state.selectedDevices.isNotEmpty()) {
                Text(
                    stringResource(
                        R.string.reliability_test_devices,
                        state.selectedDevices.joinToString { it.name },
                    ),
                    color = ReliabilityHeaderSubtitle,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                )
            }
        }
    }

    HorizontalDivider(thickness = 1.dp, color = ReliabilityRedColor)
}

@Composable
private fun DeviceSelectScreen(
    state: StressTestUiState,
    padding: PaddingValues,
    onToggle: (ScannedDevice) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onContinue: () -> Unit,
    onRescan: () -> Unit,
) {
    BackHandler(enabled = false) {}

    val nameQuery = state.deviceNameQuery
    val visibleDevices =
        remember(state.scannedDevices, nameQuery) {
            val trimmed = nameQuery.trim()
            if (trimmed.isEmpty()) {
                // Empty search → full regular scan list.
                state.scannedDevices
            } else {
                state.scannedDevices.filter { it.name.contains(trimmed, ignoreCase = true) }
            }
        }

    Box(
        Modifier
            .fillMaxSize()
            .padding(padding),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(SectionHeaderBg)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.reliability_test_select_devices),
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    fontSize = 17.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                )
                IconButton(onClick = onRescan) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.reliability_test_rescan),
                        tint = Color.White,
                    )
                }
            }

            // 2nd screenshot: Nearby header only — search lives in the results layout below.
            ReliabilityNearbyHeader(isScanning = state.isScanning)
            HorizontalDivider(thickness = 1.dp, color = ReliabilityRedColor)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        colorResource(R.color.silabs_redtheme_select_dialog_device_list_bg_color),
                    ),
            ) {
                Image(
                    painter = painterResource(R.drawable.modal_bg),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(ScreenContentPadding),
                ) {
                    state.scanError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    state.validationError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    // Results layout: Search by name → N selected → device cards.
                    DeviceNameSearchField(
                        query = nameQuery,
                        onQueryChange = onSearchQueryChange,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 8.dp),
                    )
                    Text(
                        stringResource(
                            R.string.reliability_test_selected_count,
                            state.selectedAddresses.size,
                        ),
                        modifier = Modifier.padding(bottom = 8.dp),
                        color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 88.dp),
                    ) {
                        if (state.scannedDevices.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.reliability_test_no_devices),
                                    color = Color.Gray,
                                )
                            }
                        } else if (visibleDevices.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.reliability_test_no_matching_devices),
                                    color = Color.Gray,
                                )
                            }
                        }
                        items(visibleDevices, key = { it.address }) { device ->
                            val selected = device.address in state.selectedAddresses
                            // Figma "Interoperability Card": radius 7, pad 14/16,
                            // space-between, drop shadow 2/2 blur 4 @ #000 25%.
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .shadow(
                                        elevation = 4.dp,
                                        shape = DeviceCardShape,
                                        spotColor = DeviceCardShadow,
                                        ambientColor = DeviceCardShadow,
                                    ).background(Color.White, DeviceCardShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = LocalIndication.current,
                                    ) { onToggle(device) }
                                    .padding(horizontal = 14.dp, vertical = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = { onToggle(device) },
                                        colors = RedCheckboxColors,
                                    )
                                    Column {
                                        Text(
                                            device.name,
                                            color = ReliabilityHeaderSubtitle,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Normal,
                                            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                            lineHeight = 15.sp,
                                            letterSpacing = 0.sp,
                                        )
                                        Text(
                                            if (device.isMesh) {
                                                "${device.address} · ${stringResource(R.string.reliability_test_mesh_badge)}"
                                            } else {
                                                device.address
                                            },
                                            color = ReliabilitySubHeader, // #939393
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Normal,
                                            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                            lineHeight = 16.sp,
                                            letterSpacing = 0.sp,
                                        )
                                    }
                                }
                                Text(
                                    stringResource(R.string.reliability_test_rssi_dbm, device.rssi),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                    lineHeight = 12.sp,
                                    letterSpacing = 0.sp,
                                    color = RssiGreen,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Same gate as before Figma styling: need selection, block while discovering.
        val canConfigure = state.selectedAddresses.isNotEmpty() && !state.isDiscovering
        // Figma Primary CTA visuals only — onClick still routes to goToConfiguration.
        ExtendedFloatingActionButton(
            onClick = {
                if (canConfigure) onContinue()
            },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 8.dp)
                    .height(49.dp)
                    .widthIn(min = 122.dp),
            shape = RoundedCornerShape(10.dp),
            containerColor =
                if (canConfigure) {
                    ReliabilityRedColor
                } else {
                    ReliabilityRedColor.copy(alpha = 0.4f)
                },
            contentColor = Color.White.copy(alpha = if (canConfigure) 1f else 0.8f),
            elevation =
                FloatingActionButtonDefaults.elevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                ),
        ) {
            Text(
                stringResource(R.string.reliability_test_configure),
                modifier = Modifier.padding(horizontal = 16.dp),
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (state.isDiscovering) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    // Consume taps so they do not reach the FAB / list underneath.
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        state.discoveryStatus.ifBlank {
                            stringResource(R.string.reliability_test_discovering_gatt)
                        },
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigurationScreen(
    state: StressTestUiState,
    padding: PaddingValues,
    onChange: (updater: (StressTestUiState) -> StressTestUiState) -> Unit,
    onCustomServiceSelected: (String) -> Unit,
    onCustomWriteCharSelected: (String) -> Unit,
    onCustomNotifyCharSelected: (String) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val fieldErrors =
        remember(state) {
            ConfigurationValidation.numericFieldErrors(state)
        }
    val canStartTest =
        remember(state) {
            ConfigurationValidation.isReadyToStart(state)
        }

    // Pad for IME only in Compose (do not also use activity adjustResize — that
    // leaves the host bottom nav as a white band above the keyboard).
    Box(
        Modifier
            .fillMaxSize()
            .padding(padding),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    colorResource(R.color.silabs_redtheme_select_dialog_device_list_bg_color),
                ),
        ) {
            Image(
                painter = painterResource(R.drawable.modal_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            val configScrollState = rememberScrollState()
            Box(
                Modifier
                    .fillMaxSize()
                    .imePadding(),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(configScrollState)
                        .padding(end = 10.dp)
                        .padding(bottom = 88.dp),
                ) {
                    // Expand/collapse when 2+ devices: collapsed shows 1, expanded shows all.
                    var devicesExpanded by remember { mutableStateOf(false) }
                    val selectedDevices = state.selectedDevices
                    val showDevicesToggle = selectedDevices.size >= 2
                    val visibleSelectedDevices =
                        when {
                            !showDevicesToggle || devicesExpanded -> selectedDevices
                            else -> selectedDevices.take(1)
                        }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(ScreenContentPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(
                                    R.string.reliability_test_selected_devices_count,
                                    selectedDevices.size,
                                ),
                                color = ReliabilityHeaderTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                                modifier = Modifier.weight(1f),
                            )
                            if (showDevicesToggle) {
                                IconButton(onClick = { devicesExpanded = !devicesExpanded }) {
                                    Icon(
                                        imageVector =
                                            if (devicesExpanded) {
                                                Icons.Default.ExpandLess
                                            } else {
                                                Icons.Default.ExpandMore
                                            },
                                        contentDescription =
                                            if (devicesExpanded) {
                                                stringResource(R.string.reliability_test_collapse_devices)
                                            } else {
                                                stringResource(R.string.reliability_test_expand_devices)
                                            },
                                        tint = ReliabilityHeaderTitle,
                                        modifier = Modifier.size(FigmaDropdownIndicatorSize),
                                    )
                                }
                            }
                        }
                        visibleSelectedDevices.forEach { device ->
                            Text(
                                stringResource(
                                    R.string.reliability_test_device_with_address,
                                    device.name,
                                    device.address
                                        ?: stringResource(R.string.reliability_test_no_address),
                                ),
                                color = ReliabilitySubHeader,
                                fontSize = 13.sp,
                                fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                            )
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = ReliabilityRedColor)

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(ScreenContentPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SwitchRow(
                            stringResource(R.string.reliability_test_pair_and_bond),
                            state.pairAndBond,
                        ) {
                            onChange { s -> s.copy(pairAndBond = it) }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        SwitchRow(
                            stringResource(R.string.reliability_test_extras),
                            state.advanced.extrasEnabled,
                        ) {
                            onChange { s ->
                                if (!it) {
                                    s.copy(advanced = s.advanced.copy(extrasEnabled = false))
                                } else {
                                    s.copy(
                                        advanced =
                                            s.advanced
                                                .copy(extrasEnabled = true)
                                                .withResolvedChar(
                                                    s.availableGattServices,
                                                    s.selectedCustomServiceUuid,
                                                ),
                                    )
                                }
                            }
                        }
                        if (state.advanced.extrasEnabled) {
                            NumberField(
                                stringResource(R.string.reliability_test_scan_timeout),
                                state.advanced.scanTimeoutMs,
                                error = fieldErrors[ConfigurationValidation.KEY_SCAN_TIMEOUT],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_SCAN_TIMEOUT),
                            ) {
                                onChange { s ->
                                    s.copy(advanced = s.advanced.copy(scanTimeoutMs = it))
                                }
                            }
                            NumberField(
                                stringResource(R.string.reliability_test_discover_timeout),
                                state.advanced.discoverTimeoutMs,
                                error = fieldErrors[ConfigurationValidation.KEY_DISCOVER_TIMEOUT],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_DISCOVER_TIMEOUT),
                            ) {
                                onChange { s ->
                                    s.copy(advanced = s.advanced.copy(discoverTimeoutMs = it))
                                }
                            }
                            NumberField(
                                stringResource(R.string.reliability_test_connect_timeout),
                                state.advanced.connectTimeoutMs,
                                error = fieldErrors[ConfigurationValidation.KEY_CONNECT_TIMEOUT],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_CONNECT_TIMEOUT),
                            ) {
                                onChange { s ->
                                    s.copy(advanced = s.advanced.copy(connectTimeoutMs = it))
                                }
                            }
                            NumberField(
                                stringResource(R.string.reliability_test_disconnect_timeout),
                                state.advanced.disconnectTimeoutMs,
                                error = fieldErrors[ConfigurationValidation.KEY_DISCONNECT_TIMEOUT],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_DISCONNECT_TIMEOUT),
                            ) {
                                onChange { s ->
                                    s.copy(advanced = s.advanced.copy(disconnectTimeoutMs = it))
                                }
                            }
                            Text(
                                stringResource(R.string.reliability_test_stop_condition),
                                color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                            )
                            DropdownField(
                                label = stringResource(R.string.reliability_test_stop_condition),
                                options = StopCondition.entries.map { it.label },
                                selected = state.advanced.stopCondition.label,
                                showSelectedCheck = true,
                                onSelected = { label ->
                                    onChange { s ->
                                        s.copy(
                                            advanced =
                                                s.advanced.copy(
                                                    stopCondition = StopCondition.fromLabel(label),
                                                ),
                                        )
                                    }
                                },
                            )
                            if (state.advanced.stopCondition == StopCondition.STOP_AFTER_CONSECUTIVE_FAILS) {
                                NumberField(
                                    stringResource(R.string.reliability_test_consecutive_fail_limit),
                                    state.advanced.consecutiveFailLimit,
                                    error = fieldErrors[ConfigurationValidation.KEY_CONSECUTIVE_FAILS],
                                    maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_CONSECUTIVE_FAILS),
                                ) {
                                    onChange { s ->
                                        s.copy(advanced = s.advanced.copy(consecutiveFailLimit = it))
                                    }
                                }
                            }
                            Text(
                                stringResource(R.string.reliability_test_retry_policy),
                                color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                            )
                            NumberField(
                                stringResource(R.string.reliability_test_connect_retry_count),
                                state.advanced.connectRetryCount,
                                error = fieldErrors[ConfigurationValidation.KEY_CONNECT_RETRY],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_CONNECT_RETRY),
                            ) {
                                onChange { s ->
                                    s.copy(advanced = s.advanced.copy(connectRetryCount = it))
                                }
                            }
                            // Every characteristic on the device, across all services.
                            val charOptions = advancedCharOptions(state.availableGattServices)
                            val multiService = hasMultipleCharServices(charOptions)
                            val characteristicUuidOptions = charOptions.map { it.label(multiService) }
                            val selectedCharOption =
                                charOptions.firstOrNull {
                                    TestUtils.normalizeUuid(it.charUuid) ==
                                        TestUtils.normalizeUuid(state.advanced.operationCharUuid) &&
                                        (
                                            state.advanced.operationServiceUuid.isBlank() ||
                                                TestUtils.normalizeUuid(it.serviceUuid) ==
                                                TestUtils.normalizeUuid(state.advanced.operationServiceUuid)
                                        )
                                }
                            val selectedCharSupport =
                                supportedOperationsForChar(
                                    services = state.availableGattServices,
                                    serviceUuid =
                                        selectedCharOption?.serviceUuid
                                            ?: state.advanced.operationServiceUuid,
                                    charUuid = state.advanced.operationCharUuid,
                                )
                            val effectiveSupport =
                                selectedCharSupport ?: state.advanced.operation.takeIf {
                                    state.advanced.operationCharUuid.isNotBlank()
                                }
                            val availableOperationChoices = effectiveSupport?.availableChoices().orEmpty()
                            val selectedOperation =
                                state.advanced.selectedOperation
                                    .takeIf { it in availableOperationChoices }
                                    ?: availableOperationChoices.firstOrNull()
                                    ?: state.advanced.selectedOperation
                            val writeSelected = selectedOperation == GattOperationChoice.WRITE

                            // Selected Configuration (UUID drives available Operations radios).
                            Text(
                                stringResource(R.string.reliability_test_selected_configuration),
                                color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                            )
                            DropdownField(
                                label = stringResource(R.string.reliability_test_operation_char_uuid),
                                options = characteristicUuidOptions,
                                selected =
                                    selectedCharOption?.label(multiService)
                                        ?: state.advanced.operationCharUuid.ifBlank {
                                            stringResource(R.string.reliability_test_select_operation_char)
                                        },
                                onSelected = { label ->
                                    onChange { s ->
                                        val option =
                                            charOptions.firstOrNull { it.label(multiService) == label }
                                                ?: return@onChange s
                                        val support =
                                            supportedOperationsForChar(
                                                services = s.availableGattServices,
                                                serviceUuid = option.serviceUuid,
                                                charUuid = option.charUuid,
                                            )
                                        s.copy(
                                            advanced =
                                                s.advanced.copy(
                                                    operationCharUuid = option.charUuid,
                                                    operationServiceUuid = option.serviceUuid,
                                                    operation = support ?: s.advanced.operation,
                                                    selectedOperation =
                                                        resolveSelectedOperation(
                                                            support = support,
                                                            current = s.advanced.selectedOperation,
                                                        ),
                                                ),
                                        )
                                    }
                                },
                                enabled = characteristicUuidOptions.isNotEmpty(),
                            )

                            // Operations radios; Write Method + Payload Mode follow only when Write.
                            Text(
                                stringResource(R.string.reliability_test_operation),
                                color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                            )
                            if (availableOperationChoices.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    availableOperationChoices.forEach { choice ->
                                        OperationRadioOption(
                                            text = choice.label,
                                            selected = selectedOperation == choice,
                                            onSelect = {
                                                onChange { s ->
                                                    s.copy(
                                                        advanced =
                                                            s.advanced.copy(
                                                                selectedOperation = choice,
                                                            ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    stringResource(R.string.reliability_test_operations_unknown),
                                    color = ReliabilitySubHeader,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                )
                            }
                            if (writeSelected) {
                                Text(
                                    stringResource(R.string.reliability_test_write_method),
                                    color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                                )
                                DropdownField(
                                    label = stringResource(R.string.reliability_test_write_method),
                                    options = WriteMethod.entries.map { it.label },
                                    selected = state.advanced.writeMethod.label,
                                    showSelectedCheck = true,
                                    onSelected = { label ->
                                        onChange { s ->
                                            s.copy(
                                                advanced =
                                                    s.advanced.copy(
                                                        writeMethod = WriteMethod.fromLabel(label),
                                                    ),
                                            )
                                        }
                                    },
                                )
                                Text(
                                    stringResource(R.string.reliability_test_payload_mode),
                                    color = colorResource(R.color.silabs_redtheme_checkbox_text_color),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily(Font(R.font.stolzl_medium)),
                                )
                                DropdownField(
                                    label = stringResource(R.string.reliability_test_payload_mode),
                                    options = PayloadMode.entries.map { it.label },
                                    selected = state.advanced.payloadMode.label,
                                    showSelectedCheck = true,
                                    onSelected = { label ->
                                        onChange { s ->
                                            s.copy(
                                                advanced =
                                                    s.advanced.copy(
                                                        payloadMode = PayloadMode.fromLabel(label),
                                                    ),
                                            )
                                        }
                                    },
                                )
                                when (state.advanced.payloadMode) {
                                    PayloadMode.FIXED_HEX -> {
                                        HexField(
                                            stringResource(R.string.reliability_test_fixed_hex_payload),
                                            state.advanced.fixedHexPayload,
                                            error =
                                                fieldErrors[
                                                    ConfigurationValidation.KEY_FIXED_HEX_PAYLOAD,
                                                ],
                                        ) {
                                            onChange { s ->
                                                s.copy(advanced = s.advanced.copy(fixedHexPayload = it))
                                            }
                                        }
                                    }

                                    PayloadMode.RANDOM_WITH_FIXED_SEED -> {
                                        NumberField(
                                            stringResource(R.string.reliability_test_payload_seed),
                                            state.advanced.payloadSeed,
                                            error = fieldErrors[ConfigurationValidation.KEY_PAYLOAD_SEED],
                                            maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_PAYLOAD_SEED),
                                        ) {
                                            onChange { s ->
                                                s.copy(advanced = s.advanced.copy(payloadSeed = it))
                                            }
                                        }
                                    }

                                    PayloadMode.RANDOM -> {
                                        Unit
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        SwitchRow(
                            stringResource(R.string.reliability_test_perform_gatt_testing),
                            state.gattDataTesting,
                        ) {
                            onChange { s -> s.copy(gattDataTesting = it) }
                        }

                        DropdownField(
                            label = stringResource(R.string.reliability_test_connection_phy),
                            options = PhyOption.entries.map { it.label },
                            selected = state.connectionPhy.label,
                            showSelectedCheck = true,
                            onSelected = { label ->
                                onChange { s ->
                                    s.copy(connectionPhy = PhyOption.entries.first { it.label == label })
                                }
                            },
                        )

                        NumberField(
                            stringResource(R.string.reliability_test_main_loop_count),
                            state.mainLoopNumber,
                            error = fieldErrors[ConfigurationValidation.KEY_MAIN_LOOP],
                            maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_MAIN_LOOP),
                        ) {
                            onChange { s -> s.copy(mainLoopNumber = it) }
                        }
                        NumberField(
                            stringResource(R.string.reliability_test_delay_main_loops),
                            state.delayBetweenMainLoops,
                            error = fieldErrors[ConfigurationValidation.KEY_DELAY_MAIN_LOOPS],
                            maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_DELAY_MAIN_LOOPS),
                        ) {
                            onChange { s -> s.copy(delayBetweenMainLoops = it) }
                        }

                        if (!state.gattDataTesting) {
                            NumberField(
                                stringResource(R.string.reliability_test_connection_duration),
                                state.connectionDuration,
                                error = fieldErrors[ConfigurationValidation.KEY_CONNECTION_DURATION],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_CONNECTION_DURATION),
                            ) {
                                onChange { s -> s.copy(connectionDuration = it) }
                            }
                        } else {
                            NumberField(
                                stringResource(R.string.reliability_test_gatt_iterations),
                                state.numLoopsGattTest,
                                error = fieldErrors[ConfigurationValidation.KEY_GATT_ITERATIONS],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_GATT_ITERATIONS),
                            ) {
                                onChange { s -> s.copy(numLoopsGattTest = it) }
                            }
                            NumberField(
                                stringResource(R.string.reliability_test_delay_gatt_iterations),
                                state.delayBetweenGattTests,
                                error = fieldErrors[ConfigurationValidation.KEY_DELAY_GATT],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_DELAY_GATT),
                            ) {
                                onChange { s -> s.copy(delayBetweenGattTests = it) }
                            }
                            NumberField(
                                stringResource(R.string.reliability_test_mtu_size),
                                state.mtuSize,
                                error = fieldErrors[ConfigurationValidation.KEY_MTU],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_MTU),
                            ) {
                                onChange { s -> s.copy(mtuSize = it) }
                            }

                            if (state.availableGattServices.isEmpty()) {
                                Text(
                                    stringResource(R.string.reliability_test_no_gatt_services),
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 13.sp,
                                )
                            } else {
                                val selectedService =
                                    state.availableGattServices.find { service: DiscoveredGattService ->
                                        service.serviceUuid == state.selectedCustomServiceUuid
                                    }

                                DropdownField(
                                    label = stringResource(R.string.reliability_test_service_uuid),
                                    options =
                                        state.availableGattServices.map { service ->
                                            service.serviceUuid
                                        },
                                    selected =
                                        state.selectedCustomServiceUuid
                                            ?: stringResource(R.string.reliability_test_select_service),
                                    onSelected = onCustomServiceSelected,
                                )

                                DropdownField(
                                    label = stringResource(R.string.reliability_test_gatt_test_type),
                                    options = TestCase.entries.map { it.label },
                                    selected = state.testCase.label,
                                    onSelected = { label ->
                                        onChange { s -> s.copy(testCase = TestCase.fromLabel(label)) }
                                    },
                                )

                                if (selectedService != null) {
                                    val writeOptions =
                                        when (state.testCase) {
                                            TestCase.WRITE_READ -> {
                                                selectedService.readWriteChars
                                                    .ifEmpty { selectedService.writeChars }
                                            }

                                            TestCase.WRITE_NOTIFY -> {
                                                selectedService.writeChars
                                            }
                                        }.map { it.uuid }
                                    val notifyOptions = selectedService.notifyChars.map { it.uuid }

                                    DropdownField(
                                        label = stringResource(R.string.reliability_test_write_char_uuid),
                                        options = writeOptions,
                                        selected =
                                            state.customWriteCharUuid.ifBlank {
                                                stringResource(R.string.reliability_test_select_write_char)
                                            },
                                        onSelected = onCustomWriteCharSelected,
                                        enabled = writeOptions.isNotEmpty(),
                                    )
                                    if (state.testCase == TestCase.WRITE_NOTIFY) {
                                        DropdownField(
                                            label =
                                                stringResource(
                                                    R.string.reliability_test_notify_char_uuid,
                                                ),
                                            options = notifyOptions,
                                            selected =
                                                state.customNotifyCharUuid.ifBlank {
                                                    stringResource(R.string.reliability_test_select_notify_char)
                                                },
                                            onSelected = onCustomNotifyCharSelected,
                                            enabled = notifyOptions.isNotEmpty(),
                                        )
                                    }
                                }
                            }

                            NumberField(
                                stringResource(R.string.reliability_test_write_data_size),
                                state.writeDataSize,
                                error = fieldErrors[ConfigurationValidation.KEY_WRITE_SIZE],
                                maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_WRITE_SIZE),
                            ) {
                                onChange { s -> s.copy(writeDataSize = it) }
                            }
                            if (state.testCase == TestCase.WRITE_NOTIFY) {
                                NumberField(
                                    stringResource(R.string.reliability_test_expected_notification_size),
                                    state.expectedNotificationsSize,
                                    error = fieldErrors[ConfigurationValidation.KEY_EXPECTED_NOTIFY_SIZE],
                                    maxLength = ConfigurationValidation.maxDigitsFor(ConfigurationValidation.KEY_EXPECTED_NOTIFY_SIZE),
                                ) {
                                    onChange { s -> s.copy(expectedNotificationsSize = it) }
                                }
                            }
                        }

                        // Non-field issues (devices / GATT dropdowns) when Start is blocked.
                        if (!canStartTest && fieldErrors.isEmpty()) {
                            ConfigurationValidation.validate(state)?.let { reason ->
                                Text(reason, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        state.validationError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error)
                        }
                    } // end form Column
                } // end scroll Column
                ConfigurationVerticalScrollbar(
                    scrollState = configScrollState,
                    modifier =
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .padding(top = 8.dp, bottom = 96.dp, end = 2.dp),
                )
            } // end scroll + scrollbar Box
        }

        // Disabled until all required non-dropdown fields (and GATT selections) are valid.
        ExtendedFloatingActionButton(
            onClick = { if (canStartTest) onContinue() },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(end = 16.dp, bottom = 16.dp)
                    .height(49.dp)
                    .widthIn(min = 122.dp),
            shape = RoundedCornerShape(10.dp),
            containerColor =
                if (canStartTest) {
                    ReliabilityRedColor
                } else {
                    ReliabilityRedColor.copy(alpha = 0.4f)
                },
            contentColor = if (canStartTest) Color.White else Color.White.copy(alpha = 0.8f),
            elevation =
                FloatingActionButtonDefaults.elevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                ),
        ) {
            Text(
                stringResource(R.string.reliability_test_start_test),
                modifier = Modifier.padding(horizontal = 16.dp),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TestRunScreen(
    state: StressTestUiState,
    padding: PaddingValues,
    onStartStop: () -> Unit,
    onToggleRound: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(enabled = !state.isRunning) { onBack() }

    Box(
        Modifier
            .fillMaxSize()
            .padding(padding),
    ) {
        // Fixed status header; only progress + Test rounds cards scroll.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    colorResource(R.color.silabs_redtheme_select_dialog_device_list_bg_color),
                ),
        ) {
            Image(
                painter = painterResource(R.drawable.modal_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Column(Modifier.fillMaxSize()) {
                TestRunReliabilityHeader(state = state)

                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    if (state.steps.isNotEmpty()) {
                        item(key = "progress_steps") {
                            Column(Modifier.padding(ScreenContentPadding)) {
                                Card(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 332.dp)
                                            .shadow(
                                                elevation = 4.dp,
                                                shape = TestStepsCardShape,
                                                spotColor = DeviceCardShadow,
                                                ambientColor = DeviceCardShadow,
                                            ),
                                    shape = TestStepsCardShape,
                                    colors = CardDefaults.cardColors(containerColor = Color.White),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                                ) {
                                    Column(
                                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        state.steps.take(3).forEach { step ->
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(
                                                    stringResource(
                                                        R.string.reliability_test_step_progress,
                                                        step.title,
                                                        step.currentRound,
                                                        step.totalRounds,
                                                    ),
                                                    color = ReliabilityHeaderSubtitle,
                                                    fontSize = 12.sp,
                                                    fontStyle = FontStyle.Normal,
                                                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                                )
                                                LinearProgressIndicator(
                                                    progress = { step.progress },
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .height(8.dp),
                                                    color = TiRed,
                                                    trackColor = Color(0xFFE0E0E0),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Hide empty Test rounds card until a run starts or results exist.
                    val showTestRoundsCard =
                        state.isRunning ||
                            state.roundGroups.isNotEmpty() ||
                            state.lastResults != null
                    if (showTestRoundsCard) {
                        item(key = "test_rounds_header") {
                            val hasRounds = state.roundGroups.isNotEmpty()
                            val headerShape =
                                if (hasRounds) {
                                    RoundedCornerShape(topStart = 13.dp, topEnd = 13.dp)
                                } else {
                                    TestStepsCardShape
                                }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = if (hasRounds) 0.dp else 8.dp,
                                    ),
                            ) {
                                Card(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 332.dp)
                                            .shadow(
                                                elevation = 4.dp,
                                                shape = headerShape,
                                                spotColor = DeviceCardShadow,
                                                ambientColor = DeviceCardShadow,
                                            ),
                                    shape = headerShape,
                                    colors = CardDefaults.cardColors(containerColor = Color.White),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    Column(
                                        Modifier.padding(
                                            top = 12.dp,
                                            bottom = if (hasRounds) 8.dp else 12.dp,
                                        ),
                                    ) {
                                        Text(
                                            stringResource(R.string.reliability_test_rounds),
                                            color = ReliabilitySubHeader,
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                        )
                                        state.lastResults?.let { data ->
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                stringResource(
                                                    R.string.reliability_test_summary,
                                                    TestUtils.numPassed(data),
                                                    data.results.size,
                                                    "%.0f".format(data.info.totalExecutionTimeMs),
                                                ),
                                                color = ReliabilityHeaderSubtitle,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Normal,
                                                fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                                modifier = Modifier.padding(horizontal = 12.dp),
                                            )
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        // Full-bleed under summary — edge to edge of the card.
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = ReliabilityHeaderDivider,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.roundGroups.isEmpty()) {
                        item(key = "rounds_empty") {
                            Text(
                                if (state.isRunning) {
                                    stringResource(R.string.reliability_test_waiting_first_round)
                                } else {
                                    stringResource(R.string.reliability_test_press_start)
                                },
                                color = ReliabilityHeaderTitle,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                                modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        // Nested round cards inside the white Test rounds container.
                        itemsIndexed(
                            state.roundGroups,
                            key = { _, group -> group.key },
                        ) { index, group ->
                            val isLast = index == state.roundGroups.lastIndex
                            val bodyShape =
                                if (isLast) {
                                    RoundedCornerShape(bottomStart = 13.dp, bottomEnd = 13.dp)
                                } else {
                                    RectangleShape
                                }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .then(
                                        if (isLast) {
                                            Modifier.padding(bottom = 8.dp)
                                        } else {
                                            Modifier
                                        },
                                    ).background(Color.White, bodyShape)
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = if (isLast) 12.dp else 8.dp),
                            ) {
                                ExpandableRoundCard(
                                    group = group,
                                    onToggle = { onToggleRound(group.key) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Figma Primary CTA: Stop while running; Re-run after a completed session; Start otherwise.
        val hasCompletedSession =
            state.lastResults != null ||
                state.roundGroups.isNotEmpty() ||
                state.logs.isNotEmpty()
        val fabLabel =
            when {
                state.isRunning -> stringResource(R.string.reliability_test_stop_test)
                hasCompletedSession -> stringResource(R.string.reliability_test_rerun_test)
                else -> stringResource(R.string.reliability_test_start_test)
            }
        val fabHint =
            when {
                state.isRunning -> stringResource(R.string.reliability_test_stop_hint)
                hasCompletedSession -> stringResource(R.string.reliability_test_rerun_hint)
                else -> stringResource(R.string.reliability_test_start_hint)
            }
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 16.dp),
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                tooltip = { PlainTooltip { Text(fabHint) } },
                state = rememberTooltipState(),
                modifier = Modifier.align(Alignment.BottomEnd),
            )
            {
                ExtendedFloatingActionButton(
                    onClick = onStartStop,
                    modifier =
                        Modifier
                            .height(49.dp)
                            .widthIn(min = 122.dp)
                            .semantics { contentDescription = fabHint },
                    shape = RoundedCornerShape(10.dp),
                    containerColor = ReliabilityRedColor,
                    contentColor = Color.White,
                    elevation =
                        FloatingActionButtonDefaults.elevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                            focusedElevation = 0.dp,
                            hoveredElevation = 0.dp,
                        ),
                ) {
                    Text(
                        fabLabel,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandableRoundCard(
    group: TestRoundGroup,
    onToggle: () -> Unit,
) {
    // Nested round card inside Figma Test Rounds container — same expand toggle.
    Card(
        Modifier.fillMaxWidth(),
        shape = DeviceCardShape,
        colors =
            CardDefaults.cardColors(
                containerColor =
                    when {
                        group.isActive -> Color(0xFFE3F2FD)
                        group.results.any { !it.testPass } -> Color(0xFFFFEBEE)
                        group.results.isNotEmpty() && group.results.all { it.testPass } -> Color(0xFFE8F5E9)
                        else -> Color(0xFFF5F5F5)
                    },
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current,
                        onClick = onToggle,
                    ).padding(12.dp),
            ) {
                // Title + chevron on one row (screenshot: arrow top-right with "Test Round N").
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        group.title,
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
                        color = ReliabilityHeaderSubtitle,
                        fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                    )
                    Icon(
                        if (group.expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = ReliabilityHeaderSubtitle,
                    )
                }
                Text(
                    group.subtitle,
                    fontSize = 12.sp,
                    color = ReliabilitySubHeader,
                    fontWeight = FontWeight.Normal,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                )
                if (group.isActive) {
                    Text(
                        stringResource(R.string.reliability_test_in_progress),
                        color = TiBlue,
                        fontSize = 12.sp,
                    )
                } else if (group.results.isNotEmpty()) {
                    val pass = group.results.count { it.testPass }
                    Text(
                        stringResource(
                            R.string.reliability_test_round_passed,
                            pass,
                            group.results.size,
                        ),
                        fontSize = 12.sp,
                        color = ReliabilitySubHeader,
                        fontWeight = FontWeight.Normal,
                        fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                    )
                }
            }
            AnimatedVisibility(visible = group.expanded) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    HorizontalDivider(color = ReliabilityHeaderDivider)
                    Spacer(Modifier.height(8.dp))
                    if (group.results.isEmpty()) {
                        Text(
                            stringResource(R.string.reliability_test_no_round_results),
                            color = Color.Gray,
                            fontSize = 12.sp,
                        )
                    } else {
                        group.results.forEach { result ->
                            ResultRow(result)
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(result: TestResult) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0x66FFFFFF))
            .padding(8.dp),
    ) {
        val gatt =
            result.gattTestLoopNumber?.let {
                stringResource(R.string.reliability_test_gatt_loop, it)
            } ?: stringResource(R.string.reliability_test_connection)
        Text(
            stringResource(
                R.string.reliability_test_result_title,
                gatt,
                stringResource(
                    if (result.testPass) {
                        R.string.reliability_test_pass
                    } else {
                        R.string.reliability_test_fail
                    },
                ),
            ),
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
            // Match iOS: PASS green, FAIL red (not Blinky green).
            color = if (result.testPass) Color(0xFF2E7D32) else ReliabilityRedColor,
        )
        result.errorMessage?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = ReliabilityRedColor, fontSize = 11.sp)
        }
        Text(
            stringResource(
                R.string.reliability_test_result_details,
                result.connection.toString(),
                result.bonded.toString(),
                result.write.toString(),
                result.gotExpectedNotification.toString(),
                result.readExpectedValue.toString(),
                result.disconnected.toString(),
            ),
            fontSize = 10.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
            fontWeight = FontWeight.Normal,
            color = ReliabilitySubHeader,
        )
    }
}

/**
 * Figma-style toggle: 32×13 track, 18dp thumb (circle taller than track).
 * Same contract as Material Switch — callers keep existing onChecked handlers.
 */
@Composable
private fun FigmaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbOffset by animateDpAsState(
        targetValue =
            if (checked) {
                FigmaSwitchTrackWidth - FigmaSwitchThumbSize
            } else {
                0.dp
            },
        label = "figmaSwitchThumb",
    )
    val trackColor = if (checked) ReliabilityRedColor else FigmaSwitchUncheckedTrack

    Box(
        modifier =
            modifier
                .size(width = FigmaSwitchTrackWidth, height = FigmaSwitchThumbSize)
                .toggleable(
                    value = checked,
                    onValueChange = onCheckedChange,
                    role = Role.Switch,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .align(Alignment.Center)
                .size(FigmaSwitchTrackWidth, FigmaSwitchTrackHeight)
                .background(trackColor, RoundedCornerShape(percent = 50)),
        )
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(FigmaSwitchThumbSize)
                .shadow(elevation = 1.dp, shape = CircleShape, clip = false)
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = ReliabilityHeaderSubtitle, // #525252
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
        )
        FigmaSwitch(
            checked = checked,
            onCheckedChange = onChecked,
        )
    }
}

/** Always-visible vertical scrollbar for the Configuration form. */
@Composable
private fun ConfigurationVerticalScrollbar(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.width(4.dp)) {
        val maxScroll = scrollState.maxValue
        if (maxScroll <= 0) return@BoxWithConstraints
        val viewportPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val thumbFraction = (viewportPx / (viewportPx + maxScroll)).coerceIn(0.12f, 1f)
        val thumbHeight = maxHeight * thumbFraction
        val scrollFraction = scrollState.value.toFloat() / maxScroll.toFloat()
        val thumbOffset = (maxHeight - thumbHeight) * scrollFraction
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .background(ReliabilityHeaderDivider.copy(alpha = 0.45f), RoundedCornerShape(2.dp)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(thumbHeight)
                .offset(y = thumbOffset)
                .background(ReliabilityRedColor.copy(alpha = 0.75f), RoundedCornerShape(2.dp)),
        )
    }
}

/**
 * 2nd-screenshot results search: white rounded field above the device list,
 * leading magnifying glass, "Search by name" placeholder.
 * Empty query → full scan list (caller filters).
 */
@Composable
private fun DeviceNameSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val searchShape = RoundedCornerShape(18.dp)
    Row(
        modifier =
            modifier
                .height(40.dp)
                .background(Color.White, searchShape)
                .border(1.dp, FigmaFieldBorder, searchShape)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = stringResource(R.string.content_desc_search_icon),
            tint = ReliabilitySubHeader,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle =
                TextStyle(
                    color = ReliabilityHeaderSubtitle,
                    fontSize = 15.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                ),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.reliability_test_search_by_name),
                            color = ReliabilitySubHeader,
                            fontSize = 15.sp,
                            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = stringResource(R.string.button_clear),
                    tint = ReliabilitySubHeader,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NumberField(
    label: String,
    value: String,
    error: String? = null,
    maxLength: Int = ConfigurationValidation.MAX_DIGITS_SEED,
    onValue: (String) -> Unit,
) {
    ConfigTextField(
        label = label,
        value = value,
        error = error,
        keyboardType = KeyboardType.Number,
        // Digits only, capped in length so values in the billions cannot be typed.
        filter = { new -> new.length <= maxLength && new.all { it.isDigit() } },
        onValue = onValue,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HexField(
    label: String,
    value: String,
    error: String? = null,
    onValue: (String) -> Unit,
) {
    ConfigTextField(
        label = label,
        value = value,
        error = error,
        keyboardType = KeyboardType.Ascii,
        filter = { new ->
            new.isEmpty() ||
                new.all {
                    it.isDigit() ||
                        it in 'a'..'f' ||
                        it in 'A'..'F' ||
                        it == 'x' ||
                        it == 'X' ||
                        it == ' ' ||
                        it == ':' ||
                        it == '-'
                }
        },
        onValue = onValue,
    )
}

/**
 * Outlined field container with its label sitting on the top border ("outline box label").
 * The label has a transparent background: the border is drawn manually with a gap where the
 * label sits, so it works on any page background (no white patch behind the label).
 */
@Composable
private fun OutlinedLabelBox(
    label: String,
    borderColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    var labelWidthPx by remember { mutableStateOf(0) }
    Box(modifier.fillMaxWidth().padding(top = OutlineLabelOverhang)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(min = FigmaFieldMinWidth)
                    .height(FigmaFieldHeight)
                    .background(background, FigmaFieldShape)
                    .drawBehind {
                        val strokeWidth = 1.dp.toPx()
                        val inset = strokeWidth / 2f
                        val gapStart = OutlineLabelOffsetX.toPx()
                        val gapEnd = gapStart + labelWidthPx
                        val outline =
                            Outline.Rounded(
                                RoundRect(
                                    left = inset,
                                    top = inset,
                                    right = size.width - inset,
                                    bottom = size.height - inset,
                                    cornerRadius = CornerRadius(2.dp.toPx()),
                                ),
                            )
                        // Cut the top border where the label sits.
                        clipRect(
                            left = gapStart,
                            top = -4.dp.toPx(),
                            right = gapEnd,
                            bottom = 4.dp.toPx(),
                            clipOp = ClipOp.Difference,
                        ) {
                            drawOutline(outline, borderColor, style = Stroke(width = strokeWidth))
                        }
                    }.padding(FigmaFieldContentPadding),
            contentAlignment = contentAlignment,
            content = content,
        )
        Text(
            text = label,
            color = labelColor,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_medium)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = OutlineLabelOffsetX, y = -OutlineLabelOverhang)
                    .widthIn(max = 280.dp)
                    .onSizeChanged { labelWidthPx = it.width }
                    .padding(horizontal = 4.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConfigTextField(
    label: String,
    value: String,
    error: String? = null,
    keyboardType: KeyboardType,
    filter: (String) -> Boolean,
    onValue: (String) -> Unit,
) {
    val textStyle =
        TextStyle(
            color = ReliabilityHeaderSubtitle,
            fontSize = 12.sp,
            fontFamily = FontFamily(Font(R.font.stolzl_regular)),
            fontWeight = FontWeight.Normal,
        )
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val coroutineScope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth()) {
        OutlinedLabelBox(
            label = label,
            borderColor = if (error != null) ReliabilityRedColor else FigmaFieldBorder,
            labelColor = if (error != null) ReliabilityRedColor else ReliabilitySubHeader,
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { new ->
                    if (filter(new)) {
                        onValue(new)
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoViewRequester)
                        .onFocusEvent { focusState ->
                            if (focusState.isFocused) {
                                coroutineScope.launch {
                                    // Wait for IME animation + imePadding layout pass.
                                    delay(300)
                                    bringIntoViewRequester.bringIntoView()
                                }
                            }
                        },
                singleLine = true,
                textStyle = textStyle,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        // The label now sits on the outline (see OutlinedLabelBox).
                        inner()
                    }
                },
            )
        }
        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 11.sp,
                fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                modifier = Modifier.padding(top = 4.dp, start = 2.dp),
            )
        }
    }
}

@Composable
private fun OperationRadioOption(
    text: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onSelect,
                ).padding(end = 8.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors =
                RadioButtonDefaults.colors(
                    selectedColor = ReliabilityRedColor,
                    unselectedColor = ReliabilitySubHeader,
                ),
        )
        Text(
            text = text,
            color = ReliabilityHeaderSubtitle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily(Font(R.font.stolzl_medium)),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
    label: String,
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    enabled: Boolean = true,
    showSelectedCheck: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val displayText = selected
    val contentColor =
        if (enabled) {
            ReliabilityHeaderSubtitle
        } else {
            ReliabilitySubHeader
        }
    val fieldBackground = if (enabled) Color.White else Color(0xFFF5F5F5)

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
    ) {
        OutlinedLabelBox(
            label = label,
            borderColor = FigmaFieldBorder,
            labelColor = ReliabilitySubHeader,
            background = fieldBackground,
            modifier = Modifier.menuAnchor(),
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = displayText,
                    color = contentColor,
                    fontSize = 12.sp,
                    fontFamily = FontFamily(Font(R.font.stolzl_regular)),
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    modifier = Modifier.size(FigmaDropdownIndicatorSize),
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = contentColor,
                )
            }
        }
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    },
                    trailingIcon =
                        if (showSelectedCheck && option == selected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = ReliabilityRedColor,
                                )
                            }
                        } else {
                            null
                        },
                )
            }
        }
    }
}
