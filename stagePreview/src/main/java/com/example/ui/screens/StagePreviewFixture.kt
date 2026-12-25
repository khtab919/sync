package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.example.R

// Entire screen is explicitly synthetic, and the only media is packaged still artwork.
private val demoHost=NativeStageIdentity(null,"مضيف تجريبي",selectedFrame=120,level=20)
private val demoGuest=NativeStageIdentity(null,"ضيف تجريبي",level=35)
private val demoViewer=NativeStageIdentity(null,"زائر تجريبي")
private val initialDemoComments=listOf(
    NativeStageComment("demo-1",demoViewer,"مساء الخير 👋"),
    NativeStageComment("demo-2",demoGuest,"أهلًا بكم في المعاينة"),
    NativeStageComment("demo-3",demoHost,"صور تجريبية · ليست بثًا حقيقيًا")
)
@Composable internal fun DebugStageFixture(mode:NativeStageMode,gifts:Boolean=false,onExit:()->Unit={}) {
    var draft by remember { mutableStateOf("") }
    var following by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(true) }
    var showGifts by remember { mutableStateOf(gifts) }
    var selected by remember { mutableStateOf<String?>(null) }
    var giftSound by remember { mutableStateOf(false) }
    var event by remember { mutableStateOf<PreviewGiftEvent?>(null) }
    var serial by remember { mutableIntStateOf(0) }
    var confirmedGifts by remember{mutableStateOf(emptyList<NativeStageGiftAnnouncement>())}
    val keyboard=LocalSoftwareKeyboardController.current
    var demoComments by remember { mutableStateOf(initialDemoComments) }
    var nextComment by remember { mutableIntStateOf(4) }
    val state=NativeStageUiState(mode,demoHost,"غرفة تصميم",NativeStageLink.Active,127,following,
        comments=demoComments,commentsVisible=showComments,
        seats=if(mode==NativeStageMode.Voice) listOf(NativeStageSeat(0,demoHost,host=true,speaking=true),
            NativeStageSeat(1,demoGuest,microphoneMuted=true))+(2..8).map{NativeStageSeat(it,null,locked=it==8)} else emptyList(),
        battle=if(mode==NativeStageMode.Battle) NativeStageBattle(demoGuest,1250,950,87) else null,
        draft=draft,previewOnly=true,confirmedGiftChat=confirmedGifts,hostMayEnd=true)
    BoxWithConstraints(Modifier.fillMaxSize()){
        val sheetHeight=maxHeight * if(maxWidth>maxHeight) .69f else .57f
        val eventOffset=if(maxHeight<480.dp)0.dp else 70.dp
        NativeStagePrototype(state,NativeStageActions(
            onExit=onExit,onConfirmEnd=onExit,onFollow={following=!following},onDraft={draft=it.take(300)},
            onSend={val msg=draft.trim();if(msg.isNotEmpty()){demoComments=(demoComments+NativeStageComment("demo-${nextComment++}",demoViewer,msg,System.currentTimeMillis())).takeLast(40);draft=""}},
            onToggleComments={showComments=!showComments},onGifts={keyboard?.hide();event=null;showGifts=true}
        ),giftChatArtwork={gift,bounds->
            previewGifts.firstOrNull{it.id==gift.giftId}?.let{local->
                Image(painterResource(local.poster),local.title,bounds,contentScale=ContentScale.Fit)
            }
        }) { feed,bounds ->
            Image(painterResource(if(feed==NativeStageFeed.Host)R.drawable.stage_host else R.drawable.stage_guest),
                "صورة تجريبية ثابتة",bounds,contentScale=ContentScale.Crop)
        }
        event?.let{active -> key(active.serial){OfflineGiftPlayback(active,giftSound,{if(event?.serial==active.serial)event=null},
            Modifier.align(Alignment.CenterStart).padding(start=8.dp).offset(y=eventOffset))}}
        if(showGifts) OfflineGiftSheet(selected,giftSound,{giftSound=it},{selected=it},
            onSend={gift->
                showGifts=false;selected=null
                val id=++serial
                confirmedGifts=(confirmedGifts+NativeStageGiftAnnouncement("local-$id",demoViewer,null,gift.id,
                    gift.title,1,System.currentTimeMillis(),synthetic=true)).takeLast(40)
                event=PreviewGiftEvent(id,gift)
            },
            onClose={showGifts=false;selected=null},
            modifier=Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().fillMaxWidth(),sheetHeight=sheetHeight)
    }
}
