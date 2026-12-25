package com.example.nativepoc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.livekit.android.renderer.TextureViewRenderer

/** Real SDK renderer in one stable Compose slot. The parent UI supplies the
 *  matching Django identity; no native room route is installed by the POC. */
@Composable
internal fun NativeLiveVideo(adapter:NativeLiveTransport,slot:NativeVideoSlot,modifier:Modifier=Modifier){
    val context=LocalContext.current
    val renderer=remember(adapter,slot.sid,slot.track){TextureViewRenderer(context)}
    DisposableEffect(adapter,renderer,slot){
        adapter.attach(renderer,slot)
        onDispose{adapter.detach(renderer)}
    }
    AndroidView(factory={renderer},modifier=modifier)
}

/** Mount with the experimental screen. Foreground-only in this POC: closing
 *  releases all captures instead of assuming background permissions/service. */
@Composable
internal fun NativeLiveLifecycle(adapter:NativeLiveTransport){
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,adapter){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)adapter.close()}
        lifecycle.addObserver(observer)
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))adapter.close()
        onDispose{lifecycle.removeObserver(observer);adapter.close()}
    }
}
