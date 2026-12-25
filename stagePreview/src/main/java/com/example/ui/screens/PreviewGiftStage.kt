package com.example.ui.screens

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Seven exact catalog IDs, five demo-only IDs. All amounts are fictional
 * fixture values. No pricing lookup, payment, wallet mutation or network. */
internal data class PreviewGift(val id:String,val title:String,val category:String,val demoCoins:Int,
    val poster:Int,val animation:Int,val sfx:Int,val durationMs:Long)
internal val previewGifts=listOf(
    PreviewGift("gift_heart","قلب","حب",10,R.drawable.gift_poster_heart,R.drawable.gift_anim_heart,R.raw.gift_sfx_heart,3066),
    PreviewGift("gift_coffee","قهوة","لطيفة",5,R.drawable.gift_poster_coffee,R.drawable.gift_anim_coffee,R.raw.gift_sfx_coffee,3024),
    PreviewGift("gift_clap","تصفيق","لطيفة",1,R.drawable.gift_poster_clap,R.drawable.gift_anim_clap,R.raw.gift_sfx_clap,1176),
    PreviewGift("demo_heart_ribbon","قلب بشريط","حب",25,R.drawable.gift_poster_heart_ribbon,R.drawable.gift_anim_heart_ribbon,R.raw.gift_sfx_heart_ribbon,2394),
    PreviewGift("gift_teddy","دبدوب","لطيفة",20,R.drawable.gift_poster_teddy,R.drawable.gift_anim_teddy,R.raw.gift_sfx_teddy,2898),
    PreviewGift("gift_butterfly","فراشة","لطيفة",35,R.drawable.gift_poster_butterfly,R.drawable.gift_anim_butterfly,R.raw.gift_sfx_butterfly,3024),
    PreviewGift("demo_sparkling_heart","قلب لامع","حب",50,R.drawable.gift_poster_sparkling_heart,R.drawable.gift_anim_sparkling_heart,R.raw.gift_sfx_sparkling_heart,1680),
    PreviewGift("gift_cake","كعكة","احتفال",40,R.drawable.gift_poster_cake,R.drawable.gift_anim_cake,R.raw.gift_sfx_cake,3024),
    PreviewGift("gift_star","نجمة","خيال",80,R.drawable.gift_poster_star,R.drawable.gift_anim_star,R.raw.gift_sfx_star,3024),
    PreviewGift("demo_party","احتفال","احتفال",60,R.drawable.gift_poster_party,R.drawable.gift_anim_party,R.raw.gift_sfx_party,2562),
    PreviewGift("demo_rocket","صاروخ","خيال",100,R.drawable.gift_poster_rocket,R.drawable.gift_anim_rocket,R.raw.gift_sfx_rocket,3066),
    PreviewGift("demo_shooting_star","شهاب","خيال",120,R.drawable.gift_poster_shooting_star,R.drawable.gift_anim_shooting_star,R.raw.gift_sfx_shooting_star,3024)
)
private val GiftNight=Color(0xFF121827)
private val GiftInk=Color(0xFF202D44)
private val GiftBlue=Color(0xFF3257CB)
private val GiftText=Color(0xFFDCE5F7)
private val GiftMuted=Color(0xFF9BB0C9)

@Composable internal fun OfflineGiftSheet(selected:String?,sound:Boolean,onSound:(Boolean)->Unit,
    onSelect:(String?)->Unit,onSend:(PreviewGift)->Unit,onClose:()->Unit,
    modifier:Modifier=Modifier,sheetHeight:Dp){
    val catalog=remember{previewGifts.map{NativeStageGift(it.id,it.title,it.demoCoins.toLong(),available=true,category=it.category)}}
    val tray=NativeStageGiftTrayState(catalog,selected,source=NativeGiftCatalogSource.SyntheticFixture,soundEnabled=sound)
    NativeStageGiftSheet(tray,true,NativeStageLink.Active,NativeStageActions(
        onExit=onClose,onDismissGifts=onClose,onGiftSelection={onSelect(it)},onClearGiftSelection={onSelect(null)},
        onGiftSoundToggle=onSound,onReviewGift={id->previewGifts.firstOrNull{it.id==id}?.let(onSend)}
    ),modifier,sheetHeight){gift,bounds->
        previewGifts.firstOrNull{it.id==gift.id}?.let{local->
            Image(painterResource(local.poster),local.title+" · صورة الهدية",bounds,contentScale=ContentScale.Fit)
        }
    }
}
internal data class PreviewGiftEvent(val serial:Int,val gift:PreviewGift)
@Composable internal fun OfflineGiftPlayback(event:PreviewGiftEvent,sound:Boolean,onDone:()->Unit,modifier:Modifier=Modifier){
    val context=LocalContext.current
    val motionAllowed=Build.VERSION.SDK_INT>=28 && ValueAnimator.areAnimatorsEnabled()
    val latestOnDone by rememberUpdatedState(onDone)
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,event.serial){
        val observer=LifecycleEventObserver { _, lifecycleEvent ->
            if(lifecycleEvent==Lifecycle.Event.ON_STOP) latestOnDone()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(event.serial){delay(if(motionAllowed)event.gift.durationMs+550 else 1700);latestOnDone()}
    // Local nonmusical one-shot, opt-in only, volume .2, no capture/ducking.
    DisposableEffect(event.serial,sound){
        var player:MediaPlayer?=null
        if(sound){
            runCatching{
                player=MediaPlayer.create(context,event.gift.sfx)
                player?.setVolume(.2f,.2f)
                player?.setOnCompletionListener{completed->if(player===completed){player=null;completed.release()}}
                player?.start()
            }
        }
        onDispose{player?.let{p->runCatching{p.setOnCompletionListener(null);p.release()}};player=null}
    }
    Surface(modifier.width(110.dp),shape=RoundedCornerShape(15.dp),color=Color(0xD9121827),shadowElevation=5.dp){
        Column(Modifier.padding(5.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Box(Modifier.size(94.dp)){
                if(motionAllowed&&Build.VERSION.SDK_INT>=28) AnimatedGiftImage(event.gift,Modifier.fillMaxSize())
                else Image(painterResource(event.gift.poster),null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
            }
            Text(event.gift.title,fontSize=12.sp,fontWeight=FontWeight.Bold,maxLines=1,color=Color.White)
            Text("إرسال تجريبي",fontSize=10.sp,color=GiftMuted,maxLines=1)
        }
    }
}
@RequiresApi(28)
@Composable private fun AnimatedGiftImage(gift:PreviewGift,modifier:Modifier){
    val context=LocalContext.current
    val drawable by produceState<Drawable?>(null,gift.id){
        value=withContext(Dispatchers.IO){runCatching{
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.resources,gift.animation))
        }.getOrNull()}
    }
    val d=drawable
    if(d==null) Image(painterResource(gift.poster),null,modifier,contentScale=ContentScale.Fit)
    else{
        DisposableEffect(d){
            (d as? AnimatedImageDrawable)?.let{it.repeatCount=0;it.start()}
            onDispose{(d as? AnimatedImageDrawable)?.stop()}
        }
        AndroidView(factory={ctx->ImageView(ctx).apply{scaleType=ImageView.ScaleType.FIT_CENTER}},
            modifier=modifier,onReset=null,onRelease={it.setImageDrawable(null)},
            update={if(it.drawable!==d)it.setImageDrawable(d)})
    }
}
