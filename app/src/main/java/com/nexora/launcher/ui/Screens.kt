package com.nexora.launcher.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexora.launcher.DesktopState
import com.nexora.launcher.InstallState
import com.nexora.launcher.NexoraViewModel
import com.nexora.launcher.R
import com.nexora.launcher.core.LinuxEnvironment

// ───────────────────────────── Shared pieces ─────────────────────────────

@Composable
internal fun NexCardBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NexCard),
        border = BorderStroke(1.dp, NexDarkRed),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
internal fun StatusRow(label: String, ok: Boolean, okText: String, badText: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = NexText)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
                contentDescription = null,
                tint = if (ok) Color.White else NexRed,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                if (ok) okText else badText,
                color = if (ok) Color.White else NexRed,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun RedButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: @Composable () -> Unit = {},
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = NexRed,
            contentColor = Color.White,
            disabledContainerColor = NexDarkRed.copy(alpha = 0.4f),
            disabledContentColor = NexMuted,
        ),
    ) {
        icon()
        Spacer(Modifier.size(8.dp))
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun OutlineRedButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: @Composable () -> Unit = {},
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (enabled) NexRed else NexDarkRed.copy(alpha = 0.4f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = NexRed, disabledContentColor = NexMuted),
    ) {
        icon()
        Spacer(Modifier.size(8.dp))
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun nexFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = NexRed,
    unfocusedBorderColor = NexDarkRed,
    cursorColor = NexRed,
    focusedLabelColor = NexRed,
    unfocusedLabelColor = NexMuted,
)

/** Progress output of installs (read-only, not interactive). */
@Composable
internal fun SetupLogCard(vm: NexoraViewModel) {
    if (!vm.setupRunning && vm.setupLog.isEmpty() && vm.setupError == null) return
    NexCardBox {
        if (vm.setupRunning) {
            Text("Working…", color = Color.White, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = NexRed,
                trackColor = NexDarkRed,
            )
        }
        vm.setupError?.let { Text(it, color = NexRed, fontWeight = FontWeight.Bold) }
        if (vm.setupLog.isNotEmpty()) {
            Text(
                vm.setupLog.lines().takeLast(40).joinToString("\n"),
                color = NexMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }
    }
}

// ───────────────────────────── Home ─────────────────────────────

@Composable
fun HomeScreen(vm: NexoraViewModel) {
    val install = vm.installState
    val desktop = vm.desktopState

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Image(
            painter = painterResource(R.drawable.nexora_logo),
            contentDescription = "Nexora logo",
            modifier = Modifier.size(132.dp).clip(CircleShape).border(2.dp, NexRed, CircleShape),
        )
        Text(
            "NEXORA",
            color = NexRed,
            fontSize = 34.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 6.sp,
        )
        Text("Linux desktop for Android", color = NexMuted)

        NexCardBox {
            Text("System status", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            StatusRow("Runtime (proot)", vm.prootAvailable, "Ready", "Missing")
            StatusRow(LinuxEnvironment.DISTRO_NAME, vm.installed, "Installed", "Not installed")
            StatusRow("Desktop", vm.desktopReady, "Ready", "Not prepared")
            if (vm.desktopReady) {
                StatusRow(
                    "Display",
                    desktop is DesktopState.Running,
                    "Running",
                    if (desktop is DesktopState.Starting) "Starting…" else "Stopped",
                )
            }
        }

        if (!vm.prootAvailable) {
            NexCardBox {
                Text("proot runtime not found", color = NexRed, fontWeight = FontWeight.Bold)
                Text(
                    "Add libproot.so to app/src/main/jniLibs/arm64-v8a/ and rebuild. See README.md.",
                    color = NexText,
                    fontSize = 13.sp,
                )
            }
        }

        when (install) {
            is InstallState.Running -> NexCardBox {
                Text(install.message, color = NexText)
                val p = install.progress
                if (p != null) {
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth(),
                        color = NexRed,
                        trackColor = NexDarkRed,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = NexRed,
                        trackColor = NexDarkRed,
                    )
                }
            }

            is InstallState.Failed -> NexCardBox {
                Text("Installation failed", color = NexRed, fontWeight = FontWeight.Bold)
                Text(install.reason, color = NexText, fontSize = 13.sp)
            }

            InstallState.Idle -> Unit
        }

        if (desktop is DesktopState.Failed) {
            NexCardBox {
                Text("Desktop problem", color = NexRed, fontWeight = FontWeight.Bold)
                Text(
                    desktop.reason,
                    color = NexText,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        SetupLogCard(vm)

        when {
            !vm.installed -> RedButton(
                text = "Install Linux",
                enabled = install !is InstallState.Running,
                onClick = { vm.installLinux() },
                icon = { Icon(Icons.Filled.Download, contentDescription = null) },
            )

            !vm.desktopReady -> {
                NexCardBox {
                    Text(
                        "Next: install the desktop. This downloads several hundred MB, so use Wi-Fi " +
                            "and keep the app open until it finishes.",
                        color = NexText,
                        fontSize = 13.sp,
                    )
                }
                RedButton(
                    text = "Prepare desktop",
                    enabled = vm.prootAvailable && !vm.setupRunning,
                    onClick = { vm.prepareDesktop() },
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                )
                OutlineRedButton(
                    text = "Run diagnostics",
                    enabled = vm.prootAvailable && !vm.setupRunning,
                    onClick = { vm.runDiagnostics() },
                )
            }

            else -> {
                RedButton(
                    text = when (desktop) {
                        DesktopState.Running -> "Open desktop"
                        is DesktopState.Starting -> "Starting… (tap to watch)"
                        else -> "Start desktop"
                    },
                    enabled = vm.prootAvailable && !vm.setupRunning,
                    onClick = { vm.startDesktop() },
                    icon = { Icon(Icons.Filled.DesktopWindows, contentDescription = null) },
                )
                if (desktop is DesktopState.Running || desktop is DesktopState.Starting) {
                    OutlineRedButton(
                        text = "Stop desktop",
                        onClick = { vm.stopDesktop() },
                        icon = { Icon(Icons.Filled.Stop, contentDescription = null) },
                    )
                }
            }
        }
    }
}

// ───────────────────────────── Containers ─────────────────────────────

@Composable
fun ContainersScreen(vm: NexoraViewModel) {
    var confirmDelete by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Containers", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)

        NexCardBox {
            Text(LinuxEnvironment.DISTRO_NAME, color = NexRed, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("arm64 • proot • runs as root inside the container", color = NexMuted, fontSize = 13.sp)
            StatusRow("State", vm.installed, "Installed", "Not installed")
            StatusRow("Desktop", vm.desktopReady, "Ready", "Not prepared")

            if (vm.installed) {
                if (vm.desktopReady) {
                    RedButton(
                        text = "Start desktop",
                        enabled = vm.prootAvailable && !vm.setupRunning,
                        onClick = { vm.startDesktop() },
                        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                    )
                }
                OutlineRedButton(
                    text = "Delete container",
                    onClick = { confirmDelete = true },
                    icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                )
            } else {
                RedButton(
                    text = "Install",
                    enabled = vm.installState !is InstallState.Running,
                    onClick = { vm.installLinux() },
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                )
            }
        }

        NexCardBox {
            Text("Coming soon", color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                "More distributions, GPU acceleration, sound, x86 program support (Box64 / Wine) " +
                    "and per-game profiles.",
                color = NexMuted,
                fontSize = 13.sp,
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NexCard,
            title = { Text("Delete container?", color = Color.White) },
            text = { Text("All files and programs inside the Linux container will be removed.", color = NexText) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteLinux()
                }) { Text("Delete", color = NexRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = NexMuted) }
            },
        )
    }
}

// ───────────────────────────── Settings ─────────────────────────────

@Composable
fun SettingsScreen(vm: NexoraViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Settings", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)

        NexCardBox {
            Text("About Nexora", color = NexRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            InfoLine("Version", "0.1.0 (early prototype)")
            InfoLine("Device ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
            InfoLine("Android", "API ${Build.VERSION.SDK_INT}")
        }

        NexCardBox {
            Text("Display", color = NexRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            InfoLine("Resolution", "${NexoraViewModel.DESKTOP_WIDTH}×${NexoraViewModel.DESKTOP_HEIGHT}")
            InfoLine("Connection", "local only (127.0.0.1), password protected")
        }

        NexCardBox {
            Text("Paths", color = NexRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            InfoLine("Container", vm.env.rootfsDir.absolutePath)
            InfoLine("proot", vm.env.prootBinary.absolutePath)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column {
        Text(label, color = NexMuted, fontSize = 12.sp)
        Text(value, color = NexText, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
    }
}
