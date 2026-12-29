// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.cachedDraft
import io.huly.android.core.security.scope
import io.huly.android.core.work.DEFAULT_MB
import io.huly.android.core.work.LocalVersion
import io.huly.android.core.work.PIN_INDEX
import io.huly.android.core.work.PROGRESS
import io.huly.android.core.work.QUOTA_KEY
import io.huly.android.core.work.forget
import io.huly.android.core.work.keep
import io.huly.android.core.work.pinDirectory
import io.huly.android.core.work.pinName
import io.huly.android.core.work.quotaMb
import io.huly.android.core.work.resizeCache
import io.huly.android.core.work.savedVersions
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineFiles(
    profile: Profile,
    space: Space,
    client: Collaboration,
    work: Operations,
) {
    val context = LocalContext.current.applicationContext
    val tenant = remember(profile, space) { scope(profile.id, space.id) }
    val jobs =
        remember(tenant) {
            WorkManager.getInstance(context).getWorkInfosByTagFlow("pins.$tenant").map { values ->
                values.count { it.state == WorkInfo.State.SUCCEEDED }
            }
        }
    val completed by jobs.collectAsStateWithLifecycle(0)
    var refresh by remember { mutableStateOf(0) }
    var versions by remember { mutableStateOf(persistentListOf<LocalVersion>()) }
    LaunchedEffect(tenant, refresh, completed) {
        client
            .cachedDraft(
                PIN_INDEX,
            ).map { savedVersions(it) }
            .catch { work.failed("Unable to read saved versions") }
            .collect { versions = it }
    }
    var viewing by remember { mutableStateOf<LocalVersion?>(null) }
    viewing?.let { current ->
        val path = java.io.File(context.pinDirectory(tenant), current.hash).path
        ViewerDialog(current.title, current.type, path) {
            viewing = null
        }
    }
    CacheSettings(tenant, client, work)
    if (versions.isEmpty()) Text("Use Keep offline in a file’s version history to save a copy.")
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(versions, key = { it.id }) { entry ->
            val file = java.io.File(context.pinDirectory(tenant), entry.hash)
            Column(Modifier.fillMaxWidth()) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium)
                Text("Version " + entry.number + " · " + entry.type)
                val save = exportLauncher(file.path, entry.type, work)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    if (viewer(entry.type) != Viewer.Unsupported) {
                        TextButton(onClick = { viewing = entry }) { Text("Open") }
                    }
                    TextButton(
                        enabled = !work.busy,
                        onClick = { save.launch(entry.title.safeName()) },
                    ) { Text("Save a copy") }
                    TextButton(enabled = !work.busy, onClick = {
                        work.run("Unable to release this offline copy") {
                            context.forget(tenant, client, entry)
                            refresh++
                        }
                    }) { Text("Remove offline copy") }
                }
            }
        }
    }
}

@Composable
internal fun PinAction(
    profile: Profile,
    space: Space,
    client: Collaboration,
    version: Record,
    work: Operations,
) {
    val context = LocalContext.current.applicationContext
    val name = remember(profile, space, version.id) { pinName(scope(profile.id, space.id), version.id) }
    val events = remember(name) { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name) }
    val jobs by events.collectAsStateWithLifecycle(emptyList())
    val job = jobs.firstOrNull()
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(name, job?.state) {
        client
            .cachedDraft(PIN_INDEX)
            .map { raw ->
                savedVersions(raw).any { it.id == version.id }
            }.catch { work.failed("Unable to check saved versions") }
            .collect {
                saved =
                    it
            }
    }
    when {
        saved -> Text("Available offline")
        job?.state == WorkInfo.State.RUNNING -> Text("Saving · " + job.progress.getInt(PROGRESS, 0) + "%")
        job != null && !job.state.isFinished -> Text("Waiting to download")
        else ->
            TextButton(enabled = !work.busy, onClick = {
                work.run("Could not start download") { context.keep(profile, space, client, version) }
            }) { Text(if (job?.state == WorkInfo.State.FAILED) "Retry download" else "Keep offline") }
    }
}

@Composable
private fun CacheSettings(
    tenant: String,
    client: Collaboration,
    work: Operations,
) {
    val context = LocalContext.current.applicationContext
    var quota by remember(tenant) { mutableStateOf(DEFAULT_MB) }
    var options by remember { mutableStateOf(false) }
    LaunchedEffect(tenant) {
        client
            .cachedDraft(
                QUOTA_KEY,
            ).catch { work.failed("Could not read the cache size") }
            .collect { quota = quotaMb(it) }
    }
    TextButton(onClick = { options = !options }) { Text("Cache limit · $quota MiB") }
    if (options) {
        Text("Pinned files stay available above this limit. Other cached files are removed oldest first.")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf(0, 64, 128, 256, 512, 1024, 2048, 4096).forEach { mb ->
                TextButton(enabled = !work.busy, onClick = {
                    work.run("Could not set the cache limit") {
                        context.resizeCache(tenant, client, mb)
                        quota = mb
                        options = false
                    }
                }) { Text("$mb MiB") }
            }
        }
    }
}

@Composable
private fun exportLauncher(
    path: String,
    type: String,
    work: Operations,
): androidx.activity.result.ActivityResultLauncher<String> {
    val context = LocalContext.current.applicationContext
    val file = java.io.File(path)
    return rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
        if (uri?.scheme == "content") {
            work.run("Unable to export this copy") {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                }
            }
        }
    }
}
