package com.babymonitor.feature.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.babymonitor.core.model.DiagnosticsStats
import com.babymonitor.ui.theme.CardBackground
import com.babymonitor.ui.theme.DarkBackground
import com.babymonitor.ui.theme.Purple80

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsBottomSheet(
    stats: DiagnosticsStats,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkBackground,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Connection Diagnostics",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                IconButton(
                    onClick = {
                        val text = """
                            WebRTC Diagnostics:
                            RTT: ${stats.rttMs} ms
                            Packet Loss: ${stats.packetLossPercent}%
                            Jitter: ${stats.jitterMs} ms
                            FPS: ${stats.fps}
                            Bitrate: ${stats.bitrateKbps} kbps
                            Resolution: ${stats.resolution}
                            Video Codec: ${stats.videoCodec}
                            Audio Codec: ${stats.audioCodec}
                            Network: ${stats.networkType}
                        """.trimIndent()
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Diagnostics", text))
                        Toast.makeText(context, "Diagnostics copied to clipboard", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = Purple80)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiagnosticRow("Round Trip Time (RTT)", "${stats.rttMs.toInt()} ms")
                    DiagnosticRow("Packet Loss", "%.2f%%".format(stats.packetLossPercent))
                    DiagnosticRow("Jitter", "${stats.jitterMs.toInt()} ms")
                    DiagnosticRow("Frame Rate", "${stats.fps} FPS")
                    DiagnosticRow("Bitrate", "${stats.bitrateKbps.toInt()} kbps")
                    DiagnosticRow("Stream Resolution", stats.resolution)
                    DiagnosticRow("Codecs", "${stats.videoCodec} / ${stats.audioCodec}")
                    DiagnosticRow("Network Transport", stats.networkType)
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        Text(text = value, color = Color.White, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}
