package com.stalkerott.firetv.ui.screens

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stalkerott.firetv.BuildConfig
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.data.DiagnosticEvent
import com.stalkerott.firetv.data.DiagnosticsLog
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ConnectionTestResult
import com.stalkerott.firetv.model.PortalConfig
import com.stalkerott.firetv.model.PortalProfile
import com.stalkerott.firetv.model.StbIdentityGenerator
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.CategoryChip
import com.stalkerott.firetv.ui.components.GroupFilterDialog
import com.stalkerott.firetv.ui.components.GroupFilterTrigger
import com.stalkerott.firetv.ui.components.QrCodeCard
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.components.filterCategoriesByQuery
import com.stalkerott.firetv.ui.components.tvCardBorder
import com.stalkerott.firetv.ui.components.tvCardGlow
import com.stalkerott.firetv.ui.components.tvCardScale
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.AccentRedBright
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.BorderSubtle
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.SuccessGreen
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.WarningAmber
import com.stalkerott.firetv.ui.theme.parseHexColor
import com.stalkerott.firetv.ui.util.QrCodeMatrix
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale

private val StbModels = listOf("MAG250", "MAG254", "MAG322", "MAG424")

private enum class SettingsTab(val key: String, val label: String, val icon: ImageVector) {
    PORTAL("portal", "Portal", Icons.Rounded.Settings),
    PROFILES("profiles", "Profiles", Icons.Rounded.Dns),
    GROUPS("groups", "Groups", Icons.Rounded.Folder),
    PREFS("playback", "Preferences", Icons.Rounded.Tune),
    DIAGNOSTICS("diagnostics", "Support", Icons.Rounded.BugReport)
}

private data class FieldEditRequest(
    val title: String,
    val initialValue: String,
    val placeholder: String,
    val helperText: String? = null,
    val onApply: (String) -> Unit
)

private data class RandomizeConfirmRequest(
    val title: String,
    val message: String,
    val onConfirm: () -> Unit
)

private class PortalDraft(profileName: String, config: PortalConfig) {
    val profileName = mutableStateOf(profileName)
    val portalUrl = mutableStateOf(config.portalUrl)
    val mac = mutableStateOf(config.mac.ifBlank { StbIdentityGenerator.generateMac() })
    val sn = mutableStateOf(config.sn.ifBlank { StbIdentityGenerator.generateSerialNumber() })
    val stbModel = mutableStateOf(config.stbModel.ifBlank { "MAG250" })
    val deviceId = mutableStateOf(config.deviceId)
    val deviceId2 = mutableStateOf(config.deviceId2)
    val signature = mutableStateOf(config.signature)
    val showAdvanced = mutableStateOf(false)
}

@Composable
fun SettingsScreen(
    repository: CatalogRepository,
    portalConfig: PortalConfig,
    syncState: SyncState,
    catalogVersion: Int,
    adultUnlocked: Boolean,
    epgOffsetHours: Int,
    initialTab: String = "portal",
    onConsumeInitialTab: () -> Unit = {},
    onShowToast: (String, ToastTone) -> Unit
) {
    var activeTab by rememberSaveable {
        mutableStateOf(SettingsTab.entries.firstOrNull { it.key == initialTab } ?: SettingsTab.PORTAL)
    }
    val initialTabFocus = remember { FocusRequester() }
    val tabBodyFocusRequester = remember { FocusRequester() }
    val activePortalProfile by repository.activePortalProfile.collectAsState()
    val portalDraft = remember(activePortalProfile.id, activePortalProfile.name, portalConfig) {
        PortalDraft(activePortalProfile.name, portalConfig)
    }

    LaunchedEffect(initialTab) {
        val requested = SettingsTab.entries.firstOrNull { it.key == initialTab }
        if (requested != null && requested != activeTab) {
            activeTab = requested
        }
        onConsumeInitialTab()
    }

    LaunchedEffect(Unit) {
        runCatching { initialTabFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(top = 18.dp)
    ) {
        // Top Header + TV-Native Section Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = "OpenSTB v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsTab.entries.forEach { tab ->
                    SettingsTabPill(
                        label = tab.label,
                        icon = tab.icon,
                        selected = activeTab == tab,
                        modifier = (if (tab == activeTab) Modifier.focusRequester(initialTabFocus) else Modifier)
                            .focusProperties { down = tabBodyFocusRequester },
                        onClick = { activeTab = tab }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        when (activeTab) {
            SettingsTab.PORTAL -> PortalAndSyncTab(
                repository = repository,
                draft = portalDraft,
                syncState = syncState,
                firstFocusRequester = tabBodyFocusRequester,
                onShowToast = onShowToast
            )

            SettingsTab.PROFILES -> PortalProfilesTab(
                repository = repository,
                firstFocusRequester = tabBodyFocusRequester,
                onOpenPortalEditor = { activeTab = SettingsTab.PORTAL },
                onShowToast = onShowToast
            )

            SettingsTab.GROUPS -> ManageGroupsTab(
                repository = repository,
                catalogVersion = catalogVersion,
                adultUnlocked = adultUnlocked,
                firstFocusRequester = tabBodyFocusRequester,
                onShowToast = onShowToast
            )

            SettingsTab.PREFS -> PreferencesTab(
                repository = repository,
                syncState = syncState,
                adultUnlocked = adultUnlocked,
                epgOffsetHours = epgOffsetHours,
                firstFocusRequester = tabBodyFocusRequester,
                onShowToast = onShowToast
            )

            SettingsTab.DIAGNOSTICS -> DiagnosticsAndQrTab(
                repository = repository,
                syncState = syncState,
                catalogVersion = catalogVersion,
                firstFocusRequester = tabBodyFocusRequester,
                onShowToast = onShowToast
            )
        }
    }
}

@Composable
private fun PortalAndSyncTab(
    repository: CatalogRepository,
    draft: PortalDraft,
    syncState: SyncState,
    firstFocusRequester: FocusRequester,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    val activePortalProfile by repository.activePortalProfile.collectAsState()

    var profileName by draft.profileName
    var portalUrl by draft.portalUrl
    var mac by draft.mac
    var sn by draft.sn
    var stbModel by draft.stbModel
    var deviceId by draft.deviceId
    var deviceId2 by draft.deviceId2
    var signature by draft.signature
    var showAdvanced by draft.showAdvanced

    var savingAndSyncing by remember { mutableStateOf(false) }
    var testingConnection by remember { mutableStateOf(false) }
    var connectionResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var editRequest by remember { mutableStateOf<FieldEditRequest?>(null) }
    var confirmRandomize by remember { mutableStateOf<RandomizeConfirmRequest?>(null) }

    fun buildDraftConfig(): PortalConfig = PortalConfig(
        portalUrl = portalUrl.trim(),
        mac = mac.trim().uppercase(Locale.US),
        sn = sn.trim().uppercase(Locale.US),
        stbModel = stbModel.trim().ifBlank { "MAG250" },
        deviceId = deviceId.trim(),
        deviceId2 = deviceId2.trim(),
        signature = signature.trim()
    )

    fun persistDraft() {
        val updated = activePortalProfile.copy(
            name = profileName.trim().ifBlank { "Portal" },
            config = buildDraftConfig()
        )
        repository.savePortalProfile(updated)
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SettingsCard(title = activePortalProfile.name) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvSettingField(
                    label = "Profile Name",
                    value = profileName,
                    placeholder = "e.g., Living Room",
                    modifier = Modifier.weight(0.42f),
                    fieldModifier = Modifier.focusRequester(firstFocusRequester),
                    onClick = {
                        editRequest = FieldEditRequest(
                            title = "Profile Name",
                            initialValue = profileName,
                            placeholder = "e.g., Living Room, Backup",
                            onApply = { profileName = it.trim().ifBlank { profileName } }
                        )
                    }
                )
                TvSettingField(
                    label = "Portal URL",
                    value = portalUrl,
                    placeholder = "https://portal.example",
                    modifier = Modifier.weight(0.58f),
                    onClick = {
                        editRequest = FieldEditRequest(
                            title = "Portal URL",
                            initialValue = portalUrl,
                            placeholder = "https://portal.example",
                            helperText = "Enter the portal URL from your provider (http:// or https://).",
                            onApply = { portalUrl = it.trim() }
                        )
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                TvSettingField(
                    label = "MAC Address",
                    value = mac,
                    placeholder = "00:1A:79:XX:XX:XX",
                    monospace = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        editRequest = FieldEditRequest(
                            title = "MAC Address",
                            initialValue = mac,
                            placeholder = "00:1A:79:XX:XX:XX",
                            helperText = "Format: 00:1A:79:XX:XX:XX",
                            onApply = { mac = it.trim().uppercase(Locale.US) }
                        )
                    }
                )
                TvIconActionButton(
                    icon = Icons.Rounded.Autorenew,
                    contentDescription = "Generate new MAC address",
                    onClick = {
                        val doRandomize = {
                            mac = StbIdentityGenerator.generateMac()
                            onShowToast("New MAC address generated", ToastTone.INFO)
                        }
                        if (portalUrl.isNotBlank()) {
                            confirmRandomize = RandomizeConfirmRequest(
                                title = "Generate New MAC Address?",
                                message = "Your provider may lock access to your current MAC ($mac). Generate a new one anyway?",
                                onConfirm = doRandomize
                            )
                        } else {
                            doRandomize()
                        }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                TvSettingField(
                    label = "Serial Number",
                    value = sn,
                    placeholder = "13-character serial number",
                    monospace = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        editRequest = FieldEditRequest(
                            title = "Serial Number",
                            initialValue = sn,
                            placeholder = "e.g., 8F4A2B1C9D0E3",
                            helperText = "Optional 13-character device serial number.",
                            onApply = { sn = it.trim().uppercase(Locale.US) }
                        )
                    }
                )
                TvIconActionButton(
                    icon = Icons.Rounded.Autorenew,
                    contentDescription = "Generate new serial number",
                    onClick = {
                        val doRandomize = {
                            sn = StbIdentityGenerator.generateSerialNumber()
                            onShowToast("New serial number generated", ToastTone.INFO)
                        }
                        if (portalUrl.isNotBlank()) {
                            confirmRandomize = RandomizeConfirmRequest(
                                title = "Generate New Serial Number?",
                                message = "Some providers bind access to your Serial Number. Generate a new one anyway?",
                                onConfirm = doRandomize
                            )
                        } else {
                            doRandomize()
                        }
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "STB Model",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StbModels.forEach { model ->
                        CategoryChip(
                            label = model,
                            selected = stbModel.equals(model, ignoreCase = true),
                            onClick = { stbModel = model }
                        )
                    }
                }
            }

            ActionButton(
                text = if (showAdvanced) "Hide Advanced Options" else "Advanced Options",
                icon = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                primary = false,
                onClick = { showAdvanced = !showAdvanced }
            )

            if (showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvSettingField(
                        label = "Device ID (Optional)",
                        value = deviceId,
                        placeholder = "Leave blank unless required",
                        monospace = true,
                        onClick = {
                            editRequest = FieldEditRequest(
                                title = "Device ID",
                                initialValue = deviceId,
                                placeholder = "Optional Device ID",
                                onApply = { deviceId = it.trim() }
                            )
                        }
                    )
                    TvSettingField(
                        label = "Device ID 2 (Optional)",
                        value = deviceId2,
                        placeholder = "Leave blank unless required",
                        monospace = true,
                        onClick = {
                            editRequest = FieldEditRequest(
                                title = "Device ID 2",
                                initialValue = deviceId2,
                                placeholder = "Optional Device ID 2",
                                onApply = { deviceId2 = it.trim() }
                            )
                        }
                    )
                    TvSettingField(
                        label = "Signature (Optional)",
                        value = signature,
                        placeholder = "Leave blank unless required",
                        monospace = true,
                        onClick = {
                            editRequest = FieldEditRequest(
                                title = "Signature",
                                initialValue = signature,
                                placeholder = "Optional signature",
                                onApply = { signature = it.trim() }
                            )
                        }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionButton(
                    text = if (savingAndSyncing) "Connecting…" else "Save Settings",
                    icon = Icons.Rounded.Save,
                    primary = true,
                    loading = savingAndSyncing,
                    enabled = !savingAndSyncing && !testingConnection,
                    onClick = {
                        persistDraft()
                        val draft = buildDraftConfig()
                        if (!draft.isConfigured) {
                            onShowToast("Portal settings saved", ToastTone.SUCCESS)
                            return@ActionButton
                        }
                        savingAndSyncing = true
                        scope.launch {
                            try {
                                val res = repository.testConnection(draft)
                                connectionResult = res
                                if (res.ok) {
                                    repository.triggerSync()
                                    onShowToast("Connected — syncing library…", ToastTone.SUCCESS)
                                } else {
                                    onShowToast("Saved, but connection failed", ToastTone.ERROR)
                                }
                            } finally {
                                savingAndSyncing = false
                            }
                        }
                    }
                )
                ActionButton(
                    text = if (testingConnection) "Testing…" else "Test Connection",
                    icon = Icons.Rounded.Wifi,
                    primary = false,
                    loading = testingConnection,
                    enabled = !testingConnection && !savingAndSyncing,
                    onClick = {
                        val draft = buildDraftConfig()
                        testingConnection = true
                        scope.launch {
                            try {
                                val res = repository.testConnection(draft)
                                connectionResult = res
                                onShowToast(
                                    if (res.ok) "Connected to portal" else "Connection test failed",
                                    if (res.ok) ToastTone.SUCCESS else ToastTone.ERROR
                                )
                            } finally {
                                testingConnection = false
                            }
                        }
                    }
                )
            }

            connectionResult?.let { result ->
                ConnectionStatusCard(result = result)
            }

            if (connectionResult == null && !syncState.lastError.isNullOrBlank()) {
                val hint = remember(syncState.lastErrorCode, syncState.lastError) {
                    DiagnosticsLog.plainLanguageHint(syncState.lastErrorCode, syncState.lastError)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentRed.copy(alpha = 0.16f))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Error,
                        contentDescription = null,
                        tint = AccentRedBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = hint.first,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = hint.second,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary.copy(alpha = 0.88f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    editRequest?.let { req ->
        TextEditDialog(
            request = req,
            onDismiss = { editRequest = null }
        )
    }

    confirmRandomize?.let { req ->
        Dialog(onDismissRequest = { confirmRandomize = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface)
                    .border(1.5.dp, WarningAmber.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = req.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                Text(
                    text = req.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    ActionButton(text = "Cancel", primary = false, onClick = { confirmRandomize = null })
                    ActionButton(
                        text = "Generate New",
                        icon = Icons.Rounded.Autorenew,
                        primary = true,
                        onClick = {
                            confirmRandomize = null
                            req.onConfirm()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PortalProfilesTab(
    repository: CatalogRepository,
    firstFocusRequester: FocusRequester,
    onOpenPortalEditor: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    val portalProfiles by repository.portalProfiles.collectAsState()
    val activePortalProfile by repository.activePortalProfile.collectAsState()
    var editRequest by remember { mutableStateOf<FieldEditRequest?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "portal-profiles-intro") {
            SettingsCard(title = "Portal Profiles") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Manage multiple portal connections with separate URLs and device IDs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(14.dp))
                    ActionButton(
                        text = "Add Portal",
                        icon = Icons.Rounded.Add,
                        primary = true,
                        modifier = Modifier.focusRequester(firstFocusRequester),
                        onClick = {
                            editRequest = FieldEditRequest(
                                title = "New Portal Name",
                                initialValue = "Portal ${portalProfiles.size + 1}",
                                placeholder = "e.g., Backup Portal, Sports",
                                helperText = "A new MAC address and serial number will be generated automatically.",
                                onApply = { name ->
                                    val created = repository.createPortalProfile(name.trim())
                                    scope.launch {
                                        repository.switchPortalProfile(created.id)
                                        onShowToast("Created ${created.name} — enter your Portal URL", ToastTone.SUCCESS)
                                        onOpenPortalEditor()
                                    }
                                }
                            )
                        }
                    )
                }
            }
        }

        items(items = portalProfiles, key = { it.id }) { profile ->
            val isActive = profile.id == activePortalProfile.id
            val avatarColor = parseHexColor(profile.avatarColor)
            val host = remember(profile.config.portalUrl) {
                runCatching { URI(profile.config.portalUrl).host }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: profile.config.portalUrl.ifBlank { "URL not set yet" }
            }
            val maskedMac = remember(profile.config.mac) {
                val m = profile.config.mac.trim()
                if (m.length >= 17) "${m.take(8)}:••:••:${m.takeLast(2)}" else m.ifBlank { "Auto MAC" }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isActive) Color(0xFF231820) else BgSurface)
                    .border(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) AccentRed.copy(alpha = 0.7f) else BorderSubtle.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(avatarColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = profile.name.take(1).uppercase(Locale.US),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        if (isActive) {
                            Text(
                                text = "ACTIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = SuccessGreen,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(SuccessGreen.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "$host  •  MAC $maskedMac  •  ${profile.config.stbModel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isActive) {
                        ActionButton(
                            text = "Configure",
                            icon = Icons.Rounded.Edit,
                            primary = false,
                            onClick = onOpenPortalEditor
                        )
                    } else {
                        ActionButton(
                            text = "Switch Portal",
                            icon = Icons.Rounded.Dns,
                            primary = true,
                            onClick = {
                                scope.launch {
                                    repository.switchPortalProfile(profile.id)
                                    onShowToast("Switched to ${profile.name}", ToastTone.SUCCESS)
                                    if (profile.config.isConfigured) {
                                        repository.triggerSync()
                                    } else {
                                        onOpenPortalEditor()
                                    }
                                }
                            }
                        )
                    }

                    if (portalProfiles.size > 1) {
                        ActionButton(
                            text = "Delete",
                            icon = Icons.Rounded.Delete,
                            primary = false,
                            onClick = {
                                scope.launch {
                                    val ok = repository.deletePortalProfile(profile.id)
                                    if (ok) {
                                        onShowToast("Deleted portal profile ${profile.name}", ToastTone.INFO)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    editRequest?.let { req ->
        TextEditDialog(
            request = req,
            onDismiss = { editRequest = null }
        )
    }
}

@Composable
private fun ManageGroupsTab(
    repository: CatalogRepository,
    catalogVersion: Int,
    adultUnlocked: Boolean,
    firstFocusRequester: FocusRequester,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedKind by rememberSaveable { mutableStateOf("live") }
    var groups by remember { mutableStateOf<List<Category>>(emptyList()) }
    var groupFilterQuery by rememberSaveable { mutableStateOf("") }
    var showGroupFilterDialog by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedKind, catalogVersion, adultUnlocked, refreshTrigger) {
        groups = repository.getAllCategoriesForManagement(selectedKind)
    }

    val filteredGroups = remember(groups, groupFilterQuery) {
        filterCategoriesByQuery(groups, groupFilterQuery)
    }
    val visibleCount = remember(groups) { groups.count { !it.hidden } }
    val hiddenCount = remember(groups) { groups.count { it.hidden } }
    val pinnedCount = remember(groups) { groups.count { it.pinned } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BgSurface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryChip(
                    label = "Live TV",
                    selected = selectedKind == "live",
                    modifier = Modifier.focusRequester(firstFocusRequester),
                    onClick = { selectedKind = "live" }
                )
                CategoryChip(
                    label = "Movies",
                    selected = selectedKind == "movie",
                    onClick = { selectedKind = "movie" }
                )
                CategoryChip(
                    label = "Series",
                    selected = selectedKind == "series",
                    onClick = { selectedKind = "series" }
                )
                GroupFilterTrigger(
                    query = groupFilterQuery,
                    matchCount = filteredGroups.size,
                    placeholder = "Filter groups…",
                    modifier = Modifier.weight(1f),
                    onOpenDialog = { showGroupFilterDialog = true },
                    onClear = { groupFilterQuery = "" }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$visibleCount visible • $hiddenCount hidden • $pinnedCount pinned",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ActionButton(
                    text = "Show All",
                    icon = Icons.Rounded.Visibility,
                    primary = false,
                    enabled = groups.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            repository.showAllCategories(selectedKind)
                            refreshTrigger++
                            onShowToast("All ${kindDisplayName(selectedKind)} groups shown", ToastTone.SUCCESS)
                        }
                    }
                )
                ActionButton(
                    text = "Hide All",
                    icon = Icons.Rounded.VisibilityOff,
                    primary = false,
                    enabled = groups.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            repository.hideAllCategories(selectedKind)
                            refreshTrigger++
                            onShowToast("All ${kindDisplayName(selectedKind)} groups hidden", ToastTone.INFO)
                        }
                    }
                )
            }
        }

        if (groups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No ${kindDisplayName(selectedKind)} groups yet. Sync your portal to see them.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
        } else if (filteredGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No ${kindDisplayName(selectedKind)} groups match \"${groupFilterQuery.trim()}\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(items = filteredGroups, key = { "${it.kind}-${it.externalId}" }) { cat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (cat.hidden) BgSurface.copy(alpha = 0.55f) else BgSurface)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = cat.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (cat.hidden) TextMuted else TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (cat.count > 0) {
                                    Text(
                                        text = "${cat.count}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(BgElevated)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (cat.pinned) {
                                    Text(
                                        text = "PINNED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentRedBright,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AccentRed.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (cat.censored) {
                                    Text(
                                        text = if (adultUnlocked) "18+ UNLOCKED" else "18+ LOCKED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (adultUnlocked) WarningAmber else TextMuted,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(BgElevated)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (cat.hidden) {
                                    Text(
                                        text = "HIDDEN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(BgDeep)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        CompactTogglePill(
                            label = if (cat.pinned) "Pinned" else "Pin",
                            icon = Icons.Rounded.PushPin,
                            active = cat.pinned,
                            onClick = {
                                scope.launch {
                                    repository.setCategoryPinned(selectedKind, cat.externalId, !cat.pinned)
                                    refreshTrigger++
                                }
                            }
                        )

                        CompactTogglePill(
                            label = if (cat.hidden) "Hidden" else "Visible",
                            icon = if (cat.hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            active = !cat.hidden,
                            onClick = {
                                scope.launch {
                                    repository.setCategoryHidden(selectedKind, cat.externalId, !cat.hidden)
                                    refreshTrigger++
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showGroupFilterDialog) {
        GroupFilterDialog(
            title = "Filter ${kindDisplayName(selectedKind)} Groups",
            initialQuery = groupFilterQuery,
            placeholder = "e.g., Telugu, Sports, News",
            onApply = { groupFilterQuery = it },
            onDismiss = { showGroupFilterDialog = false }
        )
    }
}

private enum class PinDialogMode { SET, UNLOCK, CHANGE }

@Composable
private fun PreferencesTab(
    repository: CatalogRepository,
    syncState: SyncState,
    adultUnlocked: Boolean,
    epgOffsetHours: Int,
    firstFocusRequester: FocusRequester,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    var hasPin by remember { mutableStateOf(repository.hasAdultPin()) }
    var pinDialogMode by remember { mutableStateOf<PinDialogMode?>(null) }
    var clearingCache by remember { mutableStateOf(false) }

    val pinStatusTitle = when {
        !hasPin -> "Parental PIN Not Set"
        adultUnlocked -> "Adult Groups Unlocked"
        else -> "Adult Groups Locked"
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SettingsCard(title = "TV Guide Time Offset") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = AccentRedBright,
                            modifier = Modifier.size(20.dp)
                        )
                        val offsetText = when {
                            epgOffsetHours > 0 -> "+${epgOffsetHours} hours"
                            epgOffsetHours < 0 -> "${epgOffsetHours} hours"
                            else -> "0 hours (Default)"
                        }
                        Text(
                            text = offsetText,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Adjust TV guide schedules to match your local time zone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        text = "-1h",
                        icon = Icons.Rounded.Remove,
                        primary = false,
                        modifier = Modifier.focusRequester(firstFocusRequester),
                        enabled = epgOffsetHours > -12,
                        onClick = { repository.setEpgOffsetHours((epgOffsetHours - 1).coerceIn(-12, 12)) }
                    )
                    ActionButton(
                        text = "Reset",
                        primary = false,
                        enabled = epgOffsetHours != 0,
                        onClick = { repository.setEpgOffsetHours(0) }
                    )
                    ActionButton(
                        text = "+1h",
                        icon = Icons.Rounded.Add,
                        primary = false,
                        enabled = epgOffsetHours < 12,
                        onClick = { repository.setEpgOffsetHours((epgOffsetHours + 1).coerceIn(-12, 12)) }
                    )
                }
            }
        }

        SettingsCard(title = "Parental Controls") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (adultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (adultUnlocked) WarningAmber else SuccessGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = pinStatusTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hide adult groups behind a 4-digit PIN.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !hasPin -> ActionButton(
                            text = "Set PIN",
                            icon = Icons.Rounded.Lock,
                            primary = true,
                            onClick = { pinDialogMode = PinDialogMode.SET }
                        )
                        adultUnlocked -> {
                            ActionButton(
                                text = "Lock",
                                icon = Icons.Rounded.Lock,
                                primary = true,
                                onClick = {
                                    repository.lockAdultContent()
                                    onShowToast("Adult groups locked", ToastTone.SUCCESS)
                                }
                            )
                            ActionButton(
                                text = "Change PIN",
                                icon = Icons.Rounded.Security,
                                primary = false,
                                onClick = { pinDialogMode = PinDialogMode.CHANGE }
                            )
                        }
                        else -> ActionButton(
                            text = "Unlock",
                            icon = Icons.Rounded.LockOpen,
                            primary = true,
                            onClick = { pinDialogMode = PinDialogMode.UNLOCK }
                        )
                    }
                }
            }
        }

        SettingsCard(title = "Storage & Cache") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Clears downloaded catalog data and images. Keeps your portals, favorites, and watch history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(14.dp))
                ActionButton(
                    text = if (clearingCache) "Clearing…" else "Clear Cache",
                    icon = Icons.Rounded.Delete,
                    primary = false,
                    loading = clearingCache,
                    enabled = !syncState.inProgress && !clearingCache,
                    onClick = {
                        clearingCache = true
                        scope.launch {
                            try {
                                repository.clearMetadataCache()
                                onShowToast("Cache cleared", ToastTone.SUCCESS)
                            } finally {
                                clearingCache = false
                            }
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    pinDialogMode?.let { mode ->
        PinEntryDialog(
            title = when (mode) {
                PinDialogMode.SET -> "Set 4-Digit PIN"
                PinDialogMode.CHANGE -> "Change 4-Digit PIN"
                PinDialogMode.UNLOCK -> "Enter 4-Digit PIN"
            },
            confirmLabel = when (mode) {
                PinDialogMode.SET, PinDialogMode.CHANGE -> "Save PIN"
                PinDialogMode.UNLOCK -> "Unlock"
            },
            onConfirm = { entered ->
                when (mode) {
                    PinDialogMode.SET, PinDialogMode.CHANGE -> {
                        repository.setAdultPin(entered)
                        hasPin = true
                        onShowToast("4-digit PIN saved", ToastTone.SUCCESS)
                    }
                    PinDialogMode.UNLOCK -> {
                        if (repository.verifyAdultPin(entered)) {
                            onShowToast("Adult groups unlocked", ToastTone.SUCCESS)
                        } else {
                            onShowToast("Incorrect PIN", ToastTone.ERROR)
                        }
                    }
                }
                pinDialogMode = null
            },
            onDismiss = { pinDialogMode = null }
        )
    }
}

@Composable
private fun DiagnosticsAndQrTab(
    repository: CatalogRepository,
    syncState: SyncState,
    catalogVersion: Int,
    firstFocusRequester: FocusRequester,
    onShowToast: (String, ToastTone) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var logRefreshTick by remember { mutableIntStateOf(0) }
    var clearingCache by remember { mutableStateOf(false) }
    var expandedEventKey by remember { mutableStateOf<String?>(null) }

    val deviceModel = remember {
        "${Build.MANUFACTURER.orEmpty().trim()} ${Build.MODEL.orEmpty().trim()}".trim().ifBlank { "Android TV" }
    }
    val abi = remember {
        Build.SUPPORTED_ABIS.firstOrNull()?.ifBlank { "unknown" } ?: "unknown"
    }
    val heapLimitMb = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.memoryClass ?: 0
    }
    val displayInfo = remember(context) {
        val dm = context.resources.displayMetrics
        "${dm.widthPixels}×${dm.heightPixels}"
    }

    val counts = syncState.counts
    val cacheStats = remember(counts) {
        "ch=${counts.channels} mov=${counts.movies} ser=${counts.series} ep=${counts.episodes} epg=${counts.epg}"
    }

    val recentEvents: List<DiagnosticEvent> = remember(logRefreshTick, catalogVersion, syncState.lastStatus) {
        DiagnosticsLog.recent(25)
    }
    val latestErrorCode = remember(logRefreshTick, catalogVersion, syncState.lastStatus) {
        DiagnosticsLog.latestErrorCode()
    }
    val latestHint = remember(latestErrorCode, syncState.lastError) {
        if (latestErrorCode != "OK") {
            DiagnosticsLog.plainLanguageHint(latestErrorCode, syncState.lastError)
        } else {
            null
        }
    }

    val issueUrl = remember(recentEvents, latestErrorCode, cacheStats, deviceModel, abi, heapLimitMb) {
        DiagnosticsLog.buildGitHubIssueUrl(
            appVersion = BuildConfig.VERSION_NAME,
            androidApi = Build.VERSION.SDK_INT,
            deviceModel = "$deviceModel ($displayInfo)",
            abi = abi,
            heapLimitMb = heapLimitMb,
            cacheStats = cacheStats
        )
    }

    val qrMatrix = remember(issueUrl) {
        runCatching { QrCodeMatrix.encode(issueUrl) }
            .getOrElse { QrCodeMatrix.encode(issueUrl.take(1100)) }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Device & catalog summary card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Status & Support",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )

                    val isOk = latestErrorCode == "OK"
                    val badgeColor = if (isOk) SuccessGreen else AccentRedBright
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.18f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(badgeColor)
                        )
                        Text(
                            text = if (isOk) "All Good" else "Needs Attention",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                latestHint?.let { hint ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentRed.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = hint.first,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = hint.second,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary.copy(alpha = 0.88f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoMetricTile("Device", deviceModel, Modifier.weight(1.3f))
                    InfoMetricTile("Display", displayInfo, Modifier.weight(1.2f))
                    InfoMetricTile("Version", "v${BuildConfig.VERSION_NAME}", Modifier.weight(0.75f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CountMetricTile("Channels", counts.channels, Modifier.weight(1f))
                    CountMetricTile("Movies", counts.movies, Modifier.weight(1f))
                    CountMetricTile("Series", counts.series, Modifier.weight(1f))
                    CountMetricTile("Episodes", counts.episodes, Modifier.weight(1f))
                    CountMetricTile("TV Guide", counts.epg, Modifier.weight(1f))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        text = if (clearingCache) "Clearing…" else "Clear Cache",
                        icon = Icons.Rounded.Delete,
                        primary = false,
                        modifier = Modifier.focusRequester(firstFocusRequester),
                        loading = clearingCache,
                        enabled = !syncState.inProgress && !clearingCache,
                        onClick = {
                            clearingCache = true
                            scope.launch {
                                try {
                                    repository.clearMetadataCache()
                                    logRefreshTick++
                                    onShowToast("Cache cleared", ToastTone.SUCCESS)
                                } finally {
                                    clearingCache = false
                                }
                            }
                        }
                    )
                    ActionButton(
                        text = "Refresh",
                        icon = Icons.Rounded.Refresh,
                        primary = false,
                        onClick = { logRefreshTick++ }
                    )
                    ActionButton(
                        text = "Clear History",
                        icon = Icons.Rounded.Delete,
                        primary = false,
                        enabled = recentEvents.isNotEmpty(),
                        onClick = {
                            DiagnosticsLog.clear()
                            expandedEventKey = null
                            logRefreshTick++
                            onShowToast("Activity log cleared", ToastTone.INFO)
                        }
                    )
                }
            }

            // Recent Activity list
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Activity (${recentEvents.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Private details hidden",
                        style = MaterialTheme.typography.labelSmall,
                        color = SuccessGreen
                    )
                }

                if (recentEvents.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No recent issues recorded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = recentEvents,
                            key = { "${it.timestampSec}-${it.code}-${it.message.hashCode()}" }
                        ) { ev ->
                            val rowKey = "${ev.timestampSec}-${ev.code}-${ev.message.hashCode()}"
                            val isExpanded = expandedEventKey == rowKey
                            val isErr = ev.code.startsWith("STK-") || ev.code.startsWith("EXO-")
                            val evHint = remember(ev.code, ev.message) {
                                DiagnosticsLog.plainLanguageHint(ev.code, ev.message)
                            }
                            val summaryText = if (isErr) {
                                evHint.first
                            } else {
                                when (ev.category.lowercase(Locale.US)) {
                                    "sync" -> "Library updated"
                                    "player" -> "Playback update"
                                    else -> "Status update"
                                }
                            }
                            val shape = RoundedCornerShape(8.dp)
                            Surface(
                                onClick = { expandedEventKey = if (isExpanded) null else rowKey },
                                modifier = Modifier.fillMaxWidth(),
                                shape = ClickableSurfaceDefaults.shape(shape = shape),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = BgDeep.copy(alpha = 0.72f),
                                    contentColor = TextPrimary,
                                    focusedContainerColor = BgElevated,
                                    focusedContentColor = TextPrimary
                                ),
                                scale = tvCardScale(1.01f),
                                border = tvCardBorder(shape = shape, focusedWidth = 1.5.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = DiagnosticsLog.formatTimestamp(ev.timestampSec),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = TextMuted
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (isErr) AccentRedBright else SuccessGreen)
                                        )
                                        Text(
                                            text = summaryText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary.copy(alpha = 0.92f),
                                            fontWeight = if (isErr) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = if (isExpanded) 4 else 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (isExpanded && isErr) {
                                        Text(
                                            text = evHint.second,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = WarningAmber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Right Column: Scannable QR Issue Reporter Card
        Column(
            modifier = Modifier
                .width(268.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(BgSurface)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Report an Issue",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Scan with your phone camera to send an issue report.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            QrCodeCard(
                matrix = qrMatrix,
                qrSize = 204.dp,
                quietZoneModules = 4
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SuccessGreen.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Portal URLs, MAC addresses, and personal info are never included.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SuccessGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun TvSettingField(
    label: String,
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    monospace: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = TextMuted
        )
        Surface(
            onClick = onClick,
            modifier = fieldModifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgDeep,
                contentColor = TextPrimary,
                focusedContainerColor = BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.015f),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, BorderSubtle.copy(alpha = 0.55f)), shape = shape),
                focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
            ),
            glow = tvCardGlow()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = value.ifBlank { placeholder },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = if (monospace && value.isNotBlank()) FontFamily.Monospace else FontFamily.Default
                    ),
                    color = if (value.isBlank()) TextMuted.copy(alpha = 0.7f) else TextPrimary,
                    fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit $label",
                    tint = TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun TvIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(9.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.size(44.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgElevated,
            contentColor = TextPrimary,
            focusedContainerColor = AccentRed,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, BorderSubtle.copy(alpha = 0.45f)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun PinEntryDialog(
    title: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val fieldFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { fieldFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BgSurface)
                .border(1.5.dp, BorderSubtle, RoundedCornerShape(14.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            OutlinedTextField(
                value = draft,
                onValueChange = { input ->
                    val digits = input.filter { it.isDigit() }.take(4)
                    draft = digits
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocusRequester),
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                placeholder = { Text("4-digit PIN", color = TextMuted) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (draft.length == 4) onConfirm(draft)
                    }
                ),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = BgElevated,
                    unfocusedContainerColor = BgDeep,
                    cursorColor = AccentRed,
                    focusedBorderColor = FocusBorderWhite,
                    unfocusedBorderColor = BorderSubtle
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                ActionButton(text = "Cancel", primary = false, onClick = onDismiss)
                ActionButton(
                    text = confirmLabel,
                    primary = true,
                    enabled = draft.length == 4,
                    onClick = { onConfirm(draft) }
                )
            }
        }
    }
}

@Composable
private fun TextEditDialog(
    request: FieldEditRequest,
    onDismiss: () -> Unit
) {
    var draft by remember(request) { mutableStateOf(request.initialValue) }
    val fieldFocusRequester = remember { FocusRequester() }
    LaunchedEffect(request) {
        delay(80L)
        runCatching { fieldFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BgSurface)
                .border(1.5.dp, BorderSubtle, RoundedCornerShape(14.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = request.title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            request.helperText?.let { help ->
                Text(
                    text = help,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocusRequester),
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                placeholder = { Text(request.placeholder, color = TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        request.onApply(draft)
                        onDismiss()
                    }
                ),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = BgElevated,
                    unfocusedContainerColor = BgDeep,
                    cursorColor = AccentRed,
                    focusedBorderColor = FocusBorderWhite,
                    unfocusedBorderColor = BorderSubtle
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                ActionButton(text = "Cancel", primary = false, onClick = onDismiss)
                ActionButton(
                    text = "Save",
                    icon = Icons.Rounded.Save,
                    primary = true,
                    onClick = {
                        request.onApply(draft)
                        onDismiss()
                    }
                )
            }
        }
    }
}

private fun kindDisplayName(kind: String): String = when (kind) {
    "live" -> "Live TV"
    "series" -> "Series"
    else -> "Movies"
}

@Composable
private fun SettingsTabPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AccentRed else BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = if (selected) AccentRedBright else BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun CompactTogglePill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) BgElevated else BgDeep,
            contentColor = if (active) TextPrimary else TextMuted,
            focusedContainerColor = AccentRed,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(BgSurface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary
        )
        content()
    }
}

@Composable
private fun ConnectionStatusCard(result: ConnectionTestResult) {
    val hint = remember(result.errorCode, result.errorMsg) {
        DiagnosticsLog.plainLanguageHint(result.errorCode, result.errorMsg)
    }
    val isSnBlocked = result.errorCode?.contains("SN1001", ignoreCase = true) == true ||
        result.errorMsg?.contains("SN1001", ignoreCase = true) == true ||
        result.errorMsg?.contains("Serial", ignoreCase = true) == true

    val accent = when {
        result.ok -> SuccessGreen
        isSnBlocked -> WarningAmber
        else -> AccentRedBright
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgDeep.copy(alpha = 0.9f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = when {
                    result.ok -> Icons.Rounded.CheckCircle
                    isSnBlocked -> Icons.Rounded.Warning
                    else -> Icons.Rounded.Error
                },
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = if (result.ok) "Connected to Portal" else hint.first,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatusPill(label = "Server", ok = result.handshakeOk)
            StatusPill(label = "Account", ok = result.profileOk)
        }

        if (!result.ok) {
            Text(
                text = hint.second,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun StatusPill(label: String, ok: Boolean) {
    val color = if (ok) SuccessGreen else AccentRedBright
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label: ${if (ok) "Connected" else "Needs attention"}",
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun CountMetricTile(
    label: String,
    count: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(BgDeep)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

@Composable
private fun InfoMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(BgDeep)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
