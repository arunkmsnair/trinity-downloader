package com.trinitytechnology.downloader

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Navy = Color(0xFF0B2545)
val Gold = Color(0xFFF2A900)
val Bg = Color(0xFFF4F6FA)
val Green = Color(0xFF1E8E3E)
val Red = Color(0xFFC62828)

@Composable
fun TrinityTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Navy,
            secondary = Gold,
            background = Bg,
            surface = Color.White,
        ),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    vm: MainViewModel,
    readClipboard: () -> String?,
    onOpen: (Job) -> Unit,
    onShare: (Job) -> Unit,
) {
    var text by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .imePadding()
            .navigationBarsPadding()
    ) {
        // Header
        Column(
            Modifier
                .fillMaxWidth()
                .background(Navy)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text("Trinity Downloader", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "YouTube • Pinterest • Instagram • Shutterstock • Freepik • Google • 1000+ sites",
                color = Gold, fontSize = 12.sp,
            )
        }

        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Paste a link") },
                maxLines = 3,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val clip = readClipboard().orEmpty()
                    if (vm.addFromText(clip) == 0) text = clip
                }) { Text("Paste & download") }
                Button(onClick = {
                    if (vm.addFromText(text) > 0) text = ""
                }) { Text("Download") }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Quality.entries.forEach { q ->
                    FilterChip(
                        selected = vm.quality == q,
                        onClick = { vm.setQuality(q) },
                        label = { Text(q.label) },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = vm.autoClipboard, onCheckedChange = { vm.setAuto(it) })
                Spacer(Modifier.width(8.dp))
                Text("Auto-download a link I copy (when I open the app)", fontSize = 13.sp)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.updateEngine() }) { Text("Update engine") }
                TextButton(onClick = { vm.clearFinished() }) { Text("Clear finished") }
            }
            if (vm.info.isNotBlank()) {
                Text(vm.info, fontSize = 12.sp, color = Color.DarkGray)
            }
        }

        if (vm.jobs.isEmpty()) {
            Text(
                "Copy a link in any app and open this app — or tap Share → Trinity Downloader.\n" +
                    "Files are saved in Download/Trinity Downloader.",
                modifier = Modifier.padding(horizontal = 16.dp),
                color = Color.Gray,
                fontSize = 13.sp,
            )
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(vm.jobs, key = { it.id }) { job ->
                JobCard(job, onOpen, onShare, onRetry = { vm.retry(job) })
            }
        }
    }
}

@Composable
fun JobCard(job: Job, onOpen: (Job) -> Unit, onShare: (Job) -> Unit, onRetry: () -> Unit) {
    var showError by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                job.fileName ?: job.url,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (job.status) {
                    JobStatus.DONE -> Icon(Icons.Filled.CheckCircle, null, tint = Green, modifier = Modifier.size(16.dp))
                    JobStatus.FAILED -> Icon(Icons.Filled.Warning, null, tint = Red, modifier = Modifier.size(16.dp))
                    else -> {}
                }
                if (job.status == JobStatus.DONE || job.status == JobStatus.FAILED) Spacer(Modifier.width(6.dp))
                val pct = if (job.status == JobStatus.RUNNING && job.progress >= 0f) "  ${job.progress.toInt()}%" else ""
                Text(job.stage + pct + "  ·  " + job.quality.label, fontSize = 12.sp, color = Color.DarkGray)
            }

            if (job.status == JobStatus.RUNNING) {
                Spacer(Modifier.height(6.dp))
                if (job.progress in 0f..100f) {
                    LinearProgressIndicator(
                        progress = { job.progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Gold,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Gold)
                }
            }

            if (job.status == JobStatus.DONE) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onOpen(job) }) {
                        Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp)); Text("Open")
                    }
                    TextButton(onClick = { onShare(job) }) {
                        Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp)); Text("Share")
                    }
                }
            }

            if (job.status == JobStatus.FAILED) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onRetry) {
                        Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp)); Text("Retry")
                    }
                    TextButton(onClick = { showError = !showError }) {
                        Text(if (showError) "Hide details" else "Details")
                    }
                }
                if (showError) {
                    Text(
                        job.error.orEmpty(),
                        fontSize = 11.sp,
                        color = Red,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFFF3F3))
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}
