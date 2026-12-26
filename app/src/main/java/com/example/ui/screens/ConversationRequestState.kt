package com.example.ui.screens

import org.json.JSONObject

internal data class ConversationRequestState(
    val state:String="established",
    val remaining:Int?=null,
    val decision:String="",
    val canSend:Boolean=true
) {
    val isIncoming get()=state=="incoming"
    val canCall get()=state in setOf("established","new")
    val message:String get()=when(state){
        "new" -> "يمكنك إرسال ثلاث رسائل حتى يقبل الطرف الآخر طلبك أو يرد."
        "waiting" -> if(canSend) "متبقٍ $remaining من الرسائل حتى يقبل الطرف الآخر." else "بلغت حد الرسائل الثلاث. انتظر الموافقة أو الرد."
        "incoming" -> "طلب مراسلة · قبول الطلب أو الرد يسمح بالمحادثة."
        "unavailable" -> "المراسلة غير متاحة حاليًا."
        else -> ""
    }
}

internal fun conversationRequestState(row:JSONObject?):ConversationRequestState {
    if(row==null)return ConversationRequestState() // older server
    val state=row.optString("state")
    if(state !in setOf("established","new","waiting","incoming","unavailable"))
        return ConversationRequestState("unavailable",0,canSend=false)
    val remaining=row.optInt("remaining",-1).takeIf{it in 0..3}
    val permitted=row.optBoolean("can_send",false) &&
        state!="unavailable" && (state !in setOf("waiting","new") || (remaining!=null&&remaining>0))
    return ConversationRequestState(state,remaining,row.optString("decision"),permitted)
}
