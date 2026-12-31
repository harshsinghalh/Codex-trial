package io.openworkspace.android

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.openworkspace.android.ui.Root

class MainActivity : ComponentActivity() {
    private val model by viewModels<WorkspaceModel>()
    private val personal by viewModels<io.openworkspace.android.personal.PersonalModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!BuildConfig.DEBUG)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val callback = takeCallback(intent)
        model.start(callback)
        setContent { Root(model, personal) }
    }
    private fun takeCallback(source: Intent): String? {
        val url=source.data
        if (source.action == Intent.ACTION_VIEW && url?.scheme=="https" && android.os.Build.VERSION.SDK_INT>=31) {
            val verified=runCatching {
                val service=getSystemService(android.content.pm.verify.domain.DomainVerificationManager::class.java)
                val association=service.getDomainVerificationUserState(packageName)
                association!=null && association.isLinkHandlingAllowed && association.hostToStateMap[url.host]==android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED
            }.getOrDefault(false)
            if(verified)model.fileLink(url.toString())
        } else if (source.data==null) model.alert(source.getStringExtra("ow"))
        val value = source.dataString?.takeIf { source.action == Intent.ACTION_VIEW && it.startsWith("$packageName://oauth/callback?") }
        source.data = null
        setIntent(Intent())
        return value
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeCallback(intent)?.let { model.start(it) }
    }
    override fun onStart() {
        super.onStart()
        model.visible(true)
    }
    override fun onStop() {
        model.visible(false)
        super.onStop()
    }
}
