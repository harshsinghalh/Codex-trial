// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.security.scope
import io.huly.android.core.work.JOB
import io.huly.android.core.work.PROGRESS
import io.huly.android.core.work.submitUpload
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private data class Transfers(
    val waiting: Int = 0,
    val progress: Int? = null,
    val retry: PersistentList<String> = persistentListOf(),
    val completed: Int = 0,
)

private fun status(jobs: List<WorkInfo>): Transfers {
    val failed = jobs.filter { it.state == WorkInfo.State.FAILED }.mapNotNull { it.outputData.getString(JOB) }
    val current = jobs.firstOrNull { it.state == WorkInfo.State.RUNNING }
    return Transfers(
        jobs.count { !it.state.isFinished },
        current?.progress?.getInt(PROGRESS, 0),
        failed.distinct().toPersistentList(),
        jobs.count { it.state == WorkInfo.State.SUCCEEDED },
    )
}

@Composable
internal fun TransferStatus(
    profile: Profile,
    space: Space,
    work: Operations,
): Int {
    val context = LocalContext.current.applicationContext
    val tenant = remember(profile.id, space.id) { scope(profile.id, space.id) }
    val stream =
        remember(tenant) {
            WorkManager.getInstance(context).getWorkInfosByTagFlow("uploads.$tenant").map(::status)
        }
    val uploads by stream.collectAsStateWithLifecycle(Transfers())
    val percent = uploads.progress
    if (percent != null) {
        Text("Uploading · $percent%")
    } else if (uploads.waiting > 0) {
        Text("Waiting to upload · " + uploads.waiting)
    }
    if (uploads.retry.isNotEmpty()) {
        TextButton(enabled = !work.busy, onClick = {
            work.run("Could not restart upload") {
                withContext(Dispatchers.IO) {
                    for (job in uploads.retry) context.submitUpload(tenant, job, profile.id)
                }
            }
        }) { Text("Retry failed uploads · " + uploads.retry.size) }
    }
    return uploads.completed
}
