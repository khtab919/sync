package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

private fun requiredUpdate(policy: JSONObject): String? {
    if (!policy.optBoolean("enforced") || policy.optInt("min_version_code") <= BuildConfig.VERSION_CODE) return null
    val url = policy.optString("update_url")
    val uri = Uri.parse(url)
    return url.takeIf { uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null }
}

@Composable
internal fun AndroidReleaseGate(origin: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val api = remember(origin) { LayaliApi(origin) }
    var checked by remember(origin) { mutableStateOf(false) }
    var updateUrl by remember(origin) { mutableStateOf<String?>(null) }
    var failedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(origin) {
        while (true) {
            try { updateUrl = requiredUpdate(api.request("/api/app-version")) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Old backend/network: leave current verified policy intact. */ }
            finally { checked = true }
            delay(30_000)
        }
    }
    val target = updateUrl
    if (checked && target == null) { content(); return }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Image(painterResource(R.drawable.relaxia_logo), "Relaxia", Modifier.size(100.dp))
            Spacer(Modifier.height(28.dp))
            if (!checked) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(uiText(com.example.R.string.ui_release_checking))
            } else {
                Text(uiText(com.example.R.string.ui_release_required), style=MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Text(uiText(com.example.R.string.ui_release_install))
                Spacer(Modifier.height(22.dp))
                Button(onClick={
                    failedOpen = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.orEmpty()))) }.isFailure
                }, modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                    Text(uiText(com.example.R.string.ui_release_download))
                }
                if(failedOpen) Text(uiText(com.example.R.string.ui_release_download_error), color=MaterialTheme.colorScheme.error)
                Text(uiText(com.example.R.string.ui_release_current)+BuildConfig.VERSION_NAME, style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
