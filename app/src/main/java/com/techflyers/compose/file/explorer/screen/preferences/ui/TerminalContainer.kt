package com.techflyers.compose.file.explorer.screen.preferences.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.preferences.constant.TerminalAppPreference
import com.techflyers.compose.file.explorer.screen.terminal.BuiltinTerminalBridge
import com.techflyers.compose.file.explorer.screen.terminal.TerminalLauncher
import kotlinx.coroutines.launch

@Composable
fun TerminalContainer() {
    val context = LocalContext.current
    var confirmUninstall by remember { mutableStateOf(false) }
    var showCodeRunners by remember { mutableStateOf(false) }
    var showCustomPackageDialog by remember { mutableStateOf(false) }
    var showCustomCommandDialog by remember { mutableStateOf(false) }
    var showTermuxInfoDialog by remember { mutableStateOf(false) }

    var installed by remember { mutableStateOf(false) }
    val prefs = globalClass.preferencesManager

    val builtinAvailable = BuiltinTerminalBridge.isAvailable
    val terminalOptions = remember(builtinAvailable) {
        buildList {
            if (builtinAvailable) add(TerminalAppPreference.BUILT_IN.ordinal)
            add(TerminalAppPreference.TERMUX.ordinal)
            add(TerminalAppPreference.CUSTOM.ordinal)
        }
    }
    val terminalAppChoices = buildList {
        if (builtinAvailable) add(stringResource(R.string.terminal_app_builtin))
        add(stringResource(R.string.terminal_app_termux))
        add(stringResource(R.string.terminal_app_custom))
    }
    val effectiveTerminalPref = if (!builtinAvailable && prefs.terminalApp == TerminalAppPreference.BUILT_IN.ordinal) {
        TerminalAppPreference.TERMUX.ordinal
    } else {
        prefs.terminalApp
    }
    val currentTerminalChoiceIdx = terminalOptions.indexOf(effectiveTerminalPref).coerceAtLeast(0)
    var isTermuxInstalled by remember { mutableStateOf(false) }
    var hasTermuxPermission by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val (termInstalled, termuxInst, termuxPerm) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Triple(
                BuiltinTerminalBridge.isInstalled(context),
                TerminalLauncher.isPackageInstalled(context, TerminalLauncher.TERMUX_PACKAGE),
                TerminalLauncher.hasTermuxPermission(context)
            )
        }
        installed = termInstalled
        isTermuxInstalled = termuxInst
        hasTermuxPermission = termuxPerm
    }

    val termuxPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasTermuxPermission = granted || TerminalLauncher.hasTermuxPermission(context)
        if (hasTermuxPermission) {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.termux_permission_granted_toast),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        } else {
            TerminalLauncher.openAppSettings(context)
        }
    }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val perm = TerminalLauncher.hasTermuxPermission(context)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                hasTermuxPermission = perm
            }
        }
    }

    Container(
        sectionId = "terminal",
        title = stringResource(R.string.terminal),
        icon = Icons.Rounded.Terminal
    ) {
        PreferenceItem(
            label = stringResource(R.string.terminal_app),
            supportingText = "Preferred terminal environment: ${terminalAppChoices[currentTerminalChoiceIdx]}",
            icon = Icons.Rounded.Terminal,
            onClick = {
                prefs.singleChoiceDialog.show(
                    title = globalClass.getString(R.string.terminal_app),
                    description = globalClass.getString(R.string.select_terminal_app_desc),
                    choices = terminalAppChoices,
                    selectedChoice = currentTerminalChoiceIdx,
                    onSelect = { idx ->
                        val selectedOrdinal = terminalOptions[idx]
                        prefs.terminalApp = selectedOrdinal
                        if (selectedOrdinal == TerminalAppPreference.TERMUX.ordinal &&
                            isTermuxInstalled &&
                            !TerminalLauncher.hasTermuxPermission(context)
                        ) {
                            if (TerminalLauncher.tryGrantPermissionViaShizuku(context)) {
                                hasTermuxPermission = true
                            } else {
                                runCatching { termuxPermissionLauncher.launch(TerminalLauncher.TERMUX_PERMISSION) }
                            }
                        }
                    }
                )
            }
        )

        if (effectiveTerminalPref == TerminalAppPreference.TERMUX.ordinal) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.termux_integration),
                supportingText = if (isTermuxInstalled) {
                    stringResource(R.string.termux_installed)
                } else {
                    stringResource(R.string.termux_not_installed)
                },
                icon = if (isTermuxInstalled) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                onClick = {
                    if (isTermuxInstalled) {
                        showTermuxInfoDialog = true
                    } else {
                        try {
                            val marketIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("market://details?id=${TerminalLauncher.TERMUX_PACKAGE}")
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(marketIntent)
                        } catch (_: Exception) {
                            val browserIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/termux/termux-app/releases")
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(browserIntent)
                        }
                    }
                }
            )

            if (isTermuxInstalled) {
                PreferenceDivider()

                PreferenceItem(
                    label = stringResource(R.string.termux_permission_status),
                    supportingText = if (hasTermuxPermission) {
                        stringResource(R.string.termux_permission_granted)
                    } else {
                        stringResource(R.string.termux_permission_not_granted)
                    },
                    icon = Icons.Rounded.Security,
                    onClick = {
                        if (!hasTermuxPermission) {
                            if (TerminalLauncher.tryGrantPermissionViaShizuku(context)) {
                                hasTermuxPermission = true
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.termux_permission_granted_toast),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                try {
                                    termuxPermissionLauncher.launch(TerminalLauncher.TERMUX_PERMISSION)
                                } catch (_: Exception) {
                                    TerminalLauncher.openAppSettings(context)
                                }
                            }
                        } else {
                            showTermuxInfoDialog = true
                        }
                    }
                )
            }
        }

        if (prefs.terminalApp == TerminalAppPreference.CUSTOM.ordinal) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.custom_terminal_package),
                supportingText = "Target Android package name: ${prefs.customTerminalPackage.ifBlank { "com.termux" }}",
                icon = Icons.Rounded.Apps,
                onClick = { showCustomPackageDialog = true }
            )

            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.custom_terminal_command),
                supportingText = "Startup shell command template: ${prefs.customTerminalCommand.ifBlank { "cd {dir}" }}",
                icon = Icons.Rounded.PlayArrow,
                onClick = { showCustomCommandDialog = true }
            )
        }

        if (builtinAvailable) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.terminal_status),
                supportingText = if (installed) {
                    stringResource(R.string.terminal_installed)
                } else {
                    stringResource(R.string.terminal_not_installed)
                },
                icon = Icons.Rounded.Dns
            )
        }

        PreferenceDivider()

        PreferenceItem(
            label = stringResource(R.string.custom_code_runners),
            supportingText = stringResource(R.string.custom_code_runners_desc),
            icon = Icons.Rounded.Code,
            onClick = { showCodeRunners = true }
        )

        if (builtinAvailable) {
            PreferenceDivider()

            PreferenceItem(
                label = stringResource(R.string.uninstall_terminal),
                supportingText = stringResource(R.string.uninstall_terminal_desc),
                icon = Icons.Rounded.DeleteForever,
                onClick = { confirmUninstall = true }
            )
        }
    }

    if (showCustomPackageDialog) {
        var tempPackage by remember { mutableStateOf(prefs.customTerminalPackage) }
        AlertDialog(
            onDismissRequest = { showCustomPackageDialog = false },
            title = { Text(stringResource(R.string.custom_terminal_package)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.custom_terminal_package_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tempPackage,
                        onValueChange = { tempPackage = it.trim() },
                        label = { Text("Package name") },
                        placeholder = { Text("e.g. com.termux") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    prefs.customTerminalPackage = tempPackage.ifBlank { "com.termux" }
                    showCustomPackageDialog = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomPackageDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showCustomCommandDialog) {
        var tempCommand by remember { mutableStateOf(prefs.customTerminalCommand) }
        AlertDialog(
            onDismissRequest = { showCustomCommandDialog = false },
            title = { Text(stringResource(R.string.custom_terminal_command)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.custom_terminal_command_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tempCommand,
                        onValueChange = { tempCommand = it },
                        label = { Text("Command template") },
                        placeholder = { Text("cd {dir}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    prefs.customTerminalCommand = tempCommand.ifBlank { "cd {dir}" }
                    showCustomCommandDialog = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomCommandDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showTermuxInfoDialog) {
        AlertDialog(
            onDismissRequest = { showTermuxInfoDialog = false },
            icon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
            title = { Text(stringResource(R.string.termux_integration)) },
            text = {
                Text(
                    text = stringResource(R.string.termux_setup_info),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { showTermuxInfoDialog = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showTermuxInfoDialog = false
                    TerminalLauncher.openAppSettings(context)
                }) {
                    Text(stringResource(R.string.open_settings))
                }
            }
        )
    }

    if (showCodeRunners) {
        CustomCodeRunnersDialog(
            onDismiss = { showCodeRunners = false }
        )
    }

    if (confirmUninstall) {
        AlertDialog(
            onDismissRequest = { confirmUninstall = false },
            icon = { Icon(Icons.Rounded.Warning, contentDescription = null) },
            title = { Text(stringResource(R.string.uninstall_terminal)) },
            text = { Text(stringResource(R.string.uninstall_terminal_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUninstall = false
                    BuiltinTerminalBridge.uninstall(context)
                    globalClass.showMsg(R.string.terminal_uninstalled)
                }) { Text(stringResource(R.string.uninstall)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstall = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private data class RunnerEntry(val ext: String, val command: String)

@Composable
private fun CustomCodeRunnersDialog(onDismiss: () -> Unit) {
    val prefs = globalClass.preferencesManager
    val runners = remember {
        val json = prefs.customCodeRunners
        val map: Map<String, String> = try {
            if (json.isBlank() || json == "{}") emptyMap()
            else appJson.decodeFromString<Map<String, String>>(json)
        } catch (_: Exception) { emptyMap() }
        mutableStateListOf(*map.map { RunnerEntry(it.key, it.value) }.toTypedArray())
    }

    var newExt by remember { mutableStateOf("") }
    var newCmd by remember { mutableStateOf("") }

    fun saveRunners() {
        val map = runners.associate { it.ext.lowercase().trim() to it.command.trim() }
        prefs.customCodeRunners = appJson.encodeToString(map)
    }

    AlertDialog(
        onDismissRequest = {
            saveRunners()
            onDismiss()
        },
        title = { Text(stringResource(R.string.custom_code_runners)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Use {file} for file path, {dir} for directory, {name} for filename without extension",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (runners.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_custom_runners),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(200.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(runners.toList(), key = { it.ext }) { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ".${entry.ext}",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = entry.command,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    runners.remove(entry)
                                    saveRunners()
                                }) {
                                    Icon(
                                        Icons.Rounded.DeleteForever,
                                        contentDescription = stringResource(R.string.delete_runner),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                )

                Text(
                    text = stringResource(R.string.add_runner),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newExt,
                        onValueChange = { newExt = it.replace(".", "").take(10) },
                        label = { Text(stringResource(R.string.extension_label)) },
                        singleLine = true,
                        modifier = Modifier.width(110.dp)
                    )
                    OutlinedTextField(
                        value = newCmd,
                        onValueChange = { newCmd = it },
                        label = { Text(stringResource(R.string.command_template_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Row {
                if (newExt.isNotBlank() && newCmd.isNotBlank()) {
                    TextButton(onClick = {
                        val ext = newExt.lowercase().trim()
                        runners.removeAll { it.ext == ext }
                        runners.add(RunnerEntry(ext, newCmd.trim()))
                        newExt = ""
                        newCmd = ""
                        saveRunners()
                    }) { Text(stringResource(R.string.add_runner)) }
                }
                TextButton(onClick = {
                    saveRunners()
                    onDismiss()
                }) { Text(stringResource(R.string.save)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
