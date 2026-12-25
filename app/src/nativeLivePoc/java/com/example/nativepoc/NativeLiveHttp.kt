package com.example.nativepoc

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/** Separate bounded QA transport for native ticket negotiation and existing read-only events. */
internal class NativeLiveHttp(private val origin:String,private val bearer:String) {
    companion object {
        private val client by lazy {
            OkHttpClient.Builder().callTimeout(8,TimeUnit.SECONDS)
                .connectTimeout(5,TimeUnit.SECONDS).readTimeout(5,TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
        }
    }
    private fun request(url:String)=Request.Builder().url(url)
        .header("Authorization","Bearer $bearer").header("Accept","application/json")
    suspend fun exchange(roomId:String,ticketUrl:String,ticket:String):JSONObject {
        require(trustedNativeTicketUrl(origin,roomId,ticketUrl)&&ticket.length in 20..100)
        return execute(request(ticketUrl).post(FormBody.Builder().add("ticket",ticket).add("transport","native").build()).build())
    }
    suspend fun state(roomId:String):JSONObject {
        nativeRoomPath(roomId)
        return execute(request(origin+"/api/live/"+roomId+"/events").get().build())
    }
    /** Isolated QA chat only. No financial, admission or owner-end command. */
    suspend fun comment(roomId:String,text:String):JSONObject {
        nativeRoomPath(roomId)
        require(text.isNotBlank() && text.length<=300)
        val body=JSONObject().put("action","comment").put("text",text).toString()
        return execute(request(origin+"/api/live/"+roomId+"/events")
            .post(body.toRequestBody("application/json".toMediaType())).build())
    }
    private suspend fun execute(request:Request):JSONObject {
        val transport=withContext(Dispatchers.IO){client}
        return suspendCancellableCoroutine{continuation->
            val call=transport.newCall(request)
            continuation.invokeOnCancellation{call.cancel()}
            call.enqueue(object:Callback{
                override fun onFailure(call:Call,e:IOException){
                    continuation.resumeWithException(IOException("native_live_network"))
                }
                override fun onResponse(call:Call,response:Response){
                    val result=runCatching{
                        response.use {
                            if(!it.isSuccessful)throw IOException("native_live_unavailable")
                            val body=it.body?:throw IOException("native_live_invalid_response")
                            require(body.contentType()?.subtype=="json")
                            val source=body.source()
                            if(source.request(1_048_577L))throw IOException("native_live_response_too_large")
                            JSONObject(source.readUtf8())
                        }
                    }
                    result.fold({continuation.resume(it)},{continuation.resumeWithException(IOException("native_live_invalid_response"))})
                }
            })
        }
    }
    override fun toString()="NativeLiveHttp(redacted)"
}
