package com.pokechampions.tracker.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.UserPreferences

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportCsv { content ->
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportJson { content ->
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (content != null) {
                viewModel.importJson(content)
            }
        }
    }

    SettingsScreen(
        preferences = preferences,
        backupStatus = backupStatus,
        onSelectLanguage = viewModel::setGameLanguage,
        onSelectRoiProfile = viewModel::setRoiProfile,
        onToggleDebugSnapshots = viewModel::setSaveDebugSnapshots,
        onToggleDebugLog = viewModel::setShowDebugLog,
        onExportCsv = { exportCsvLauncher.launch("poke_champions_matches.csv") },
        onExportJson = { exportJsonLauncher.launch("poke_champions_backup.json") },
        onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/plain")) },
        modifier = modifier,
    )
}

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    backupStatus: String?,
    onSelectLanguage: (GameLanguage) -> Unit,
    onSelectRoiProfile: (RoiProfileType) -> Unit,
    onToggleDebugSnapshots: (Boolean) -> Unit,
    onToggleDebugLog: (Boolean) -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "설정",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "게임 언어",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GameLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = preferences.gameLanguage == lang,
                            onClick = { onSelectLanguage(lang) },
                            label = { Text(lang.displayName) },
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "화면 비율 보정",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "대부분의 기기(20:9 · 16:9 · 4:3)는 '자동' 설정을 권장합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        RoiProfileType.AUTO,
                        RoiProfileType.RATIO_20_9,
                        RoiProfileType.RATIO_16_9,
                    ).forEach { profile ->
                        FilterChip(
                            selected = preferences.roiProfile == profile,
                            onClick = { onSelectRoiProfile(profile) },
                            label = { Text(profile.label.substringBefore(" ")) },
                        )
                    }
                }
            }
        }

        BackupSectionCard(
            backupStatus = backupStatus,
            onExportCsv = onExportCsv,
            onExportJson = onExportJson,
            onImportJson = onImportJson,
        )

        if (BuildConfig.DEBUG) {
            DebugOptionsCard(
                saveSnapshots = preferences.saveDebugSnapshots,
                showDebugLog = preferences.showDebugLog,
                onToggleSnapshots = onToggleDebugSnapshots,
                onToggleDebugLog = onToggleDebugLog,
            )
        }

        DisclaimerCard()
    }
}

@Composable
private fun DebugOptionsCard(
    saveSnapshots: Boolean,
    showDebugLog: Boolean,
    onToggleSnapshots: (Boolean) -> Unit,
    onToggleDebugLog: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "개발자 인식 로그 표시",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "트래커 메인 화면 하단에 실시간 인식 진단 로그를 표시합니다",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = showDebugLog,
                    onCheckedChange = onToggleDebugLog,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "디버그 스냅샷 보관",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "캡처된 프레임을 갤러리에 저장해 인식 정확도 개선에 활용합니다",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = saveSnapshots,
                    onCheckedChange = onToggleSnapshots,
                )
            }
        }
    }
}

@Composable
private fun DisclaimerCard() {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "앱 정보 및 면책 조항",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (versionName.isNotBlank()) {
                    Text(
                        text = "v$versionName",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "본 앱은 인터넷 권한 없이 100% 기기 내부에서만 동작하는 비공식 팬 제작 전적 기록 도구입니다. " +
                    "화면 캡처 데이터는 외부로 전송되거나 공유되지 않습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Nintendo, Creatures Inc., GAME FREAK Inc., The Pokémon Company와 공식적인 제휴·후원·승인 관계가 없습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BackupSectionCard(
    backupStatus: String?,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "전적 백업 · 내보내기",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "모든 전적 데이터는 기기 내부에만 저장됩니다. CSV 또는 JSON으로 직접 백업·복원할 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) {
                    Text("CSV 내보내기")
                }
                OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f)) {
                    Text("JSON 백업")
                }
            }
            OutlinedButton(onClick = onImportJson, modifier = Modifier.fillMaxWidth()) {
                Text("JSON 백업 가져오기 (중복 자동 제외)")
            }
            if (backupStatus != null) {
                Text(
                    text = backupStatus,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
