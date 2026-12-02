package com.nexora.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexora.launcher.DesktopState
import com.nexora.launcher.NexoraViewModel

@Composable
fun AppsScreen(vm: NexoraViewModel) {
    var showAdd by remember { mutableStateOf(false) }
    var packages by remember { mutableStateOf("") }
    var packageError by remember { mutableStateOf<String?>(null) }

    val ready = vm.installed && vm.desktopReady && vm.prootAvailable

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Apps & games", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)

        if (!ready) {
            NexCardBox {
                Text("Desktop not ready", color = NexRed, fontWeight = FontWeight.Bold)
                Text(
                    "Install Linux and prepare the desktop on the Home screen first.",
                    color = NexText,
                    fontSize = 13.sp,
                )
            }
        }

        vm.apps.toList().forEach { app ->
            NexCardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(app.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            app.command,
                            color = NexMuted,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    IconButton(onClick = { vm.removeApp(app) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = NexMuted)
                    }
                }
                RedButton(
                    text = "Launch",
                    enabled = ready && vm.desktopState !is DesktopState.Starting,
                    onClick = { vm.launchApp(app) },
                    icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                )
            }
        }

        OutlineRedButton(
            text = "Add app or game",
            onClick = { showAdd = true },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        )

        NexCardBox {
            Text("Install software", color = NexRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(
                "Type Ubuntu package names (for example: supertux or supertuxkart). " +
                    "After installing, add the program with \"Add app or game\" using its command.",
                color = NexMuted,
                fontSize = 13.sp,
            )
            OutlinedTextField(
                value = packages,
                onValueChange = {
                    packages = it
                    packageError = null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Package names") },
                isError = packageError != null,
                supportingText = packageError?.let { { Text(it, color = NexRed) } },
                colors = nexFieldColors(),
            )
            RedButton(
                text = "Install",
                enabled = ready && !vm.setupRunning && packages.isNotBlank(),
                onClick = { packageError = vm.installPackages(packages) },
                icon = { Icon(Icons.Filled.Download, contentDescription = null) },
            )
        }

        SetupLogCard(vm)

        NexCardBox {
            Text("Good to know", color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                "Programs must be built for arm64 Linux. Graphics are software-rendered for now, so " +
                    "2D and light games run best. There is no sound yet. Windows and x86 programs " +
                    "need Box64/Wine, which is planned for a later version.",
                color = NexMuted,
                fontSize = 13.sp,
            )
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var command by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = NexCard,
            title = { Text("Add app or game", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text("Name") },
                        colors = nexFieldColors(),
                    )
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        singleLine = true,
                        label = { Text("Command (e.g. supertux2)") },
                        colors = nexFieldColors(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && command.isNotBlank(),
                    onClick = {
                        vm.addApp(name, command)
                        showAdd = false
                    },
                ) { Text("Add", color = NexRed) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text("Cancel", color = NexMuted) }
            },
        )
    }
}
