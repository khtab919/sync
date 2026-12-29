package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/** Displays real server-issued creator items, never exposes originals to unpaid viewers. */
@Composable
internal fun CreatorContentCard(
    api:LayaliApi,item:JSONObject,mine:Boolean,
    onChanged:(JSONObject)->Unit,onDeleted:()->Unit,
    onPlayReel:(Int)->Unit,onOpenService:(JSONObject)->Unit,
    homePresentation:Boolean=false,communityPhoto:Boolean=false,onOwner:()->Unit={}
){
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    val type=item.optString("kind")
    val id=item.optInt("id")
    val label=when(type){"photo"->"صورة مدفوعة";"reel"->"ريلز";else->item.optString("category","خدمة")}
    val title=if(type=="service")item.optString("title")else item.optString("caption").ifBlank{label}
    val locked=item.optBoolean("locked")
    val image=when(type){
        "photo"->if(locked)item.optString("preview_url")else item.optString("media_url")
        "reel"->item.optString("preview_url")
        else->item.optString("image_url")
    }
    val endpoint=when(type){"photo"->"/api/paid-posts/"+id;"reel"->"/api/reels/"+id;else->"/api/services/"+id}
    var photoAspect by remember(image){mutableFloatStateOf(16f/9f)}
    val fixedCommunityPhoto=homePresentation && type=="photo" && communityPhoto
    var liked by remember(id,item.optBoolean("liked")) { mutableStateOf(item.optBoolean("liked")) }
    var likeCount by remember(id,item.optLong("like_count",-1)) { mutableLongStateOf(item.optLong("like_count",-1)) }
    var commentCount by remember(id,item.optLong("comment_count",-1)) { mutableLongStateOf(item.optLong("comment_count",-1)) }
    var likeBusy by remember(id){mutableStateOf(false)}
    var busy by remember(id,type){mutableStateOf(false)}
    var error by remember(id,type){mutableStateOf("")}
    var purchase by remember(id,type){mutableStateOf(false)}
    var deletion by remember(id,type){mutableStateOf(false)}
    var editing by remember(id,type){mutableStateOf(false)}
    var menu by remember(id,type){mutableStateOf(false)}
    var draft by remember(id,type){mutableStateOf(title)}
    var price by remember(id,type){mutableStateOf(item.optInt("price_cents").toString())}
    var key by remember(id,type){mutableStateOf(UUID.randomUUID().toString())}
    fun perform(block:suspend()->Unit){
        if(busy)return
        busy=true;error=""
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message?:"تعذّر إتمام العملية"}
            finally{busy=false}
        }
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(if(fixedCommunityPhoto) 18.dp else if(homePresentation) 14.dp else 20.dp),
        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.fillMaxWidth().padding(if(homePresentation) 8.dp else 14.dp),verticalArrangement=Arrangement.spacedBy(if(homePresentation) 4.dp else 9.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                if(homePresentation){
                    val name=item.publicAccountName("owner_name")
                    Row(Modifier.weight(1f).clickable(onClick=onOwner),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        ReferenceAvatar(name,item.optInt("owner_frame"),38,item.optString("owner_avatar_url"))
                        Column(Modifier.weight(1f)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(name,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,
                                    maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
                                if(item.optBoolean("identity_verified"))Icon(Icons.Rounded.Verified, uiText(com.example.R.string.ui_verified),Modifier.size(14.dp),tint=MaterialTheme.colorScheme.primary)
                            }
                            val id=publicAccountId(item.optString("owner_public_id"))
                            val date=item.optString("created_at").takeIf{it.length>=10}?.take(10)?.replace('-','/').orEmpty()
                            val detail=listOf(if(id.isNotBlank())"معرّف $id" else "",date).filter{it.isNotBlank()}.joinToString(" · ")
                            if(detail.isNotBlank())Text(detail,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }else {
                    Text(if(type=="photo"&&item.optInt("price_cents")==0)uiText(com.example.R.string.ui_photo) else label,color=MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                }
                if(locked){
                    Icon(Icons.Rounded.Lock,null,Modifier.size(16.dp))
                    Text(" "+item.optInt("price_cents")+" كوين")
                }
                if(mine)Box {
                    IconButton(onClick={menu=true}){Icon(Icons.Rounded.MoreVert, uiText(com.example.R.string.ui_manage_post))}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_edit))},onClick={menu=false;editing=true})
                        DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_delete))},onClick={menu=false;deletion=true})
                    }
                }
            }
            if(!homePresentation || item.optString("caption").isNotBlank()) Text(if(homePresentation)item.optString("caption") else title,style=if(homePresentation)MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            if(image.startsWith("https://")){
                Box(Modifier.fillMaxWidth().then(when {
                    fixedCommunityPhoto -> Modifier.aspectRatio(2.0f).clip(RoundedCornerShape(12.dp)).testTag("community-photo-$id")
                    homePresentation -> Modifier.aspectRatio(photoAspect.coerceIn(1f,3f))
                    else -> Modifier.height(210.dp)
                })){
                    if (!locked && type == "photo") OpenableFittedPhoto(image,Modifier.fillMaxSize(),fittedInline=homePresentation,onNaturalAspect={if(homePresentation&&!fixedCommunityPhoto&&it.isFinite()&&it>0)photoAspect=it})
                    else ReferenceImage(image,Modifier.fillMaxSize(),if(homePresentation) ContentScale.Fit else ContentScale.Crop,onNaturalAspect={if(homePresentation&&!fixedCommunityPhoto&&it.isFinite()&&it>0)photoAspect=it})
                    if(locked)Surface(
                        color=Color(0xB20F2342),shape=RoundedCornerShape(16.dp),
                        modifier=Modifier.align(Alignment.Center)){
                        Text(uiText(com.example.R.string.ui_paid_preview),color=Color.White,
                            modifier=Modifier.padding(14.dp))
                    }
                }
            }
            when{
                type=="service"->{
                    Text(item.optString("description"),style=MaterialTheme.typography.bodySmall)
                    Button(onClick={onOpenService(item)},modifier=Modifier.fillMaxWidth()){
                        Text(uiText(com.example.R.string.ui_view_service))
                    }
                }
                locked->Button(onClick={purchase=true},enabled=!busy,
                    modifier=Modifier.fillMaxWidth(),
                    colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF0F2342))){
                    Text(uiText(com.example.R.string.ui_unlock_prefix)+item.optInt("price_cents")+" كوين")
                }
                type=="reel"->OutlinedButton(onClick={onPlayReel(id)},
                    modifier=Modifier.fillMaxWidth()){Text(uiText(com.example.R.string.ui_play_reel))}
            }
            if(homePresentation && type=="photo"){
                val share=photoShareReference(item,api.origin)
                val canLike=item.optInt("engagement_version")>=1 && item.optBoolean("can_like") && !locked && !mine
                if(!fixedCommunityPhoto)HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                    if(canLike) TextButton(enabled=!likeBusy,onClick={
                        likeBusy=true;error=""
                        scope.launch{
                            try{
                                val result=api.request("/api/paid-posts/$id/like","POST",JSONObject().put("enabled",!liked))
                                if(!result.has("liked")||result.optLong("like_count",-1)<0)throw IllegalStateException("reaction unconfirmed")
                                liked=result.getBoolean("liked");likeCount=result.getLong("like_count")
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){error="تعذّر تسجيل الإعجاب. جرّب مجددًا."}
                            finally{likeBusy=false}
                        }
                    },modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=2.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Icon(if(liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if(liked)"إلغاء الإعجاب" else "إعجاب",Modifier.size(20.dp),
                                tint=if(liked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            Text(if(likeCount>=0)"إعجاب $likeCount" else uiText(com.example.R.string.ui_like),style=MaterialTheme.typography.labelSmall,maxLines=1)
                        }
                    }
                    if(!canLike && item.optInt("engagement_version")>=1 && likeCount>=0) Column(Modifier.weight(1f).heightIn(min=48.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp,Alignment.CenterVertically)){
                        Icon(Icons.Rounded.FavoriteBorder,if(mine)"عدد الإعجابات بمنشورك" else "عدد الإعجابات",
                            Modifier.size(20.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("إعجاب $likeCount",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
                    }
                    if(item.optBoolean("comments_allowed"))Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                        PublicationComments(api,"photo",id, count=commentCount.takeIf{it>=0},onCount={commentCount=it},stacked=true)
                    }
                    if(share!=null)TextButton(onClick={
                        try{
                            val intent=Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT,share)
                            context.startActivity(Intent.createChooser(intent,"مشاركة الصورة"))
                        }catch(_:Exception){error="تعذّرت مشاركة الرابط."}
                    },modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=2.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Icon(Icons.Rounded.Share, uiText(com.example.R.string.ui_share),Modifier.size(20.dp));Text(uiText(com.example.R.string.ui_share),style=MaterialTheme.typography.labelSmall,maxLines=1)
                        }
                    }
                }
                if(mine&&item.optInt("engagement_version")>=1)Text(uiText(com.example.R.string.ui_own_post_notice),
                    Modifier.align(Alignment.End),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    if(purchase)AlertDialog(onDismissRequest={purchase=false},
        title={Text(uiText(com.example.R.string.ui_payment_confirm))},
        text={Text(uiText(com.example.R.string.ui_content_unlock_prefix)+item.optInt("price_cents")+" كوين؟ سيتم الخصم مرة واحدة بعد موافقتك.")},
        confirmButton={TextButton(onClick={purchase=false;perform{
            val result=api.request("/api/content/"+type+"/"+id+"/unlock","POST",
                JSONObject().put("price_cents",item.optInt("price_cents"))
                    .put("request_key",key))
            onChanged(result.getJSONObject("item").put("kind",type))
        }}){Text(uiText(com.example.R.string.ui_purchase_confirm))}},
        dismissButton={TextButton(onClick={purchase=false}){Text(uiText(com.example.R.string.ui_cancel))}})
    if(deletion)AlertDialog(onDismissRequest={deletion=false},
        title={Text(uiText(com.example.R.string.ui_delete_post))},
        text={Text(uiText(com.example.R.string.ui_delete_post_financial_notice))},
        confirmButton={TextButton(onClick={deletion=false;perform{
            api.request(endpoint,"DELETE")
            onDeleted()
        }}){Text(uiText(com.example.R.string.ui_delete))}},
        dismissButton={TextButton(onClick={deletion=false}){Text(uiText(com.example.R.string.ui_cancel))}})
    if(editing)AlertDialog(onDismissRequest={editing=false},
        title={Text(uiText(com.example.R.string.ui_edit_post))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(value=draft,onValueChange={draft=it.take(500)},
                label={Text(uiText(com.example.R.string.ui_title_description))})
            OutlinedTextField(value=price,
                onValueChange={price=it.filter(Char::isDigit).take(7)},
                label={Text(uiText(com.example.R.string.ui_coin_price))})
        }},
        confirmButton={TextButton(
            enabled=!busy&&price.toIntOrNull() in (if(type=="reel"||type=="photo")0..1000000 else 1..1000000),
            onClick={editing=false;perform{
                val payload=JSONObject().put(if(type=="service")"title"else"caption",draft.trim())
                    .put("price_cents",price.toInt())
                val result=api.request(endpoint,"PATCH",payload)
                val updated=when(type){
                    "photo"->result.getJSONObject("item").put("kind","photo")
                    "reel"->JSONObject(item.toString()).put("caption",draft.trim())
                        .put("price_cents",price.toInt())
                    else->result.put("kind","service")
                }
                onChanged(updated)
            }}
        ){Text(uiText(com.example.R.string.ui_save))}},
        dismissButton={TextButton(onClick={editing=false}){Text(uiText(com.example.R.string.ui_cancel))}})
}

/** Only the exact same-origin canonical public photo link can enter Android's Sharesheet.
 * Do not share signed media grants, captions, private or paid references. */
internal fun photoShareReference(item:JSONObject,origin:String):String? {
    if(item.optInt("engagement_version")<1 || item.optBoolean("owner_only",true) ||
        item.optBoolean("locked",true) || item.optInt("price_cents",-1)!=0) return null
    val id=item.positiveServerId("id")?:return null
    val base=Uri.parse(origin)
    if(base.scheme!="https" || base.host.isNullOrBlank() || base.userInfo!=null ||
        !base.query.isNullOrEmpty() || base.fragment!=null) return null
    val expected=origin.trimEnd('/')+"/s/photo/$id"
    return item.optString("share_url").takeIf{ it==expected }
}

/** Free public reel references only; no fallback, media grant, or foreign URL. */
internal fun reelShareReference(item:JSONObject,origin:String):String? {
    if(item.optBoolean("owner_only",true)||item.optBoolean("locked",true)||item.optInt("price_cents",-1)!=0)return null
    val id=item.positiveServerId("id")?:return null
    val base=Uri.parse(origin)
    if(base.scheme!="https"||base.host.isNullOrBlank()||base.userInfo!=null||
        !base.query.isNullOrEmpty()||base.fragment!=null)return null
    return item.optString("share_url").takeIf{it==origin.trimEnd('/')+"/s/reel/$id"}
}
