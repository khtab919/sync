package com.example.data.api

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class ApiException(val code: String) : Exception(code)

/** Only the known call-configuration 503 is safe and actionable to expose.
 * All other 5xx responses keep the generic service error. */
internal fun httpApiErrorCode(path: String, status: Int, serverCode: String?): String =
    when {
        status == 503 && path == "/api/calls" && serverCode == "calls_setup_required" -> "calls_setup_required"
        status == 503 && serverCode == "content_review_unavailable" -> "content_review_unavailable"
        status >= 500 -> "server_unavailable"
        else -> serverCode ?: "server_error_$status"
    }


/** Bound JSON bodies before parsing, including untrusted proxy error pages. */
internal const val MaxApiResponseBytes = 4 * 1024 * 1024
internal fun readApiResponseJson(input: InputStream?, status: Int, limit: Int = MaxApiResponseBytes): JSONObject {
    require(limit > 0)
    val success = status in 200..299
    val result = try {
        input?.use { stream ->
            val output = ByteArrayOutputStream(minOf(limit, 8192))
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                if (read > limit - total) throw ApiException("server_unavailable")
                output.write(buffer, 0, read)
                total += read
            }
            JSONObject(output.toString(Charsets.UTF_8.name()))
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    if (result != null) return result
    if (success) throw ApiException("server_unavailable")
    // Non-JSON error responses still follow ordinary HTTP status handling.
    return JSONObject()
}


/** Passwords stay in memory; only revocable session tokens can be persisted. */
class LayaliApi internal constructor(private val baseUrl: String, private val sessionStore: SessionStore? = null,
    private val fixtureRequest: (suspend (String, String, JSONObject?) -> JSONObject)? = null) {
    val origin: String get() = baseUrl.trimEnd('/')
    internal val storageScope: String get() = relaxiaStorageScope(origin)
    @Volatile var token: String? = null
        private set
    var sessionSaved: Boolean = false
        private set

    init {
        val url = URL(baseUrl)
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null)
    }

    suspend fun upload(context: android.content.Context, uri: android.net.Uri, purpose: String, clipStart:Int=0, clipEnd:Int=0, progress:(Float)->Unit={}): JSONObject = withContext(Dispatchers.IO) {
        val maximum = if(purpose=="reel")96*1024*1024 else 8*1024*1024
        val temporary=java.io.File.createTempFile("relaxia-upload-",".bin",context.cacheDir)
        try {
            val digest=java.security.MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input -> temporary.outputStream().use { output ->
                val buffer=ByteArray(65536);var size=0
                while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;if(n==0)continue;size+=n;if(size>maximum)throw ApiException("file_too_large");output.write(buffer,0,n);digest.update(buffer,0,n)}
            }} ?: throw ApiException("invalid_file")
            if(temporary.length()<16L)throw ApiException("invalid_file")
            currentCoroutineContext().ensureActive()
            // During a staged deployment older servers still accept the original upload API.
            val version=request("/health/").optInt("upload_version")
            if((temporary.length()>20L*1024*1024 || clipStart>0 || clipEnd>0) && version<3) throw ApiException("server_update_required")
            if(version<2){
                val legacy=request("/api/upload","POST",JSONObject().put("purpose",purpose).put("data",android.util.Base64.encodeToString(temporary.readBytes(),android.util.Base64.NO_WRAP)))
                withContext(Dispatchers.Main){progress(1f)}
                return@withContext legacy
            }
            val checksum=digest.digest().joinToString(""){"%02x".format(it)}
            val preferences=context.getSharedPreferences("relaxia_uploads",android.content.Context.MODE_PRIVATE)
            val pendingKey=java.security.MessageDigest.getInstance("SHA-256").digest((storageScope+":"+token+":"+purpose+":"+clipStart+":"+clipEnd+":"+checksum).toByteArray()).joinToString(""){"%02x".format(it)}
            val requestKey=preferences.getString(pendingKey,null) ?: java.util.UUID.randomUUID().toString().also{preferences.edit().putString(pendingKey,it).commit()}
            val session=request("/api/uploads","POST",JSONObject().put("purpose",purpose).put("size",temporary.length()).put("sha256",checksum).put("clip_start",clipStart).put("clip_end",clipEnd).put("request_key",requestKey))
            val id=session.getString("id");var offset=session.getLong("offset")
            if(offset<0L || offset>temporary.length())throw ApiException("invalid_upload_offset")
            withContext(Dispatchers.Main){progress(offset.toFloat()/temporary.length())}
            java.io.RandomAccessFile(temporary,"r").use { input ->
                val buffer=ByteArray(262144)
                while(offset<temporary.length()){
                    currentCoroutineContext().ensureActive()
                    input.seek(offset);val n=input.read(buffer);if(n<=0)throw ApiException("invalid_file")
                    val payload=JSONObject().put("offset",offset).put("data",android.util.Base64.encodeToString(buffer,0,n,android.util.Base64.NO_WRAP))
                    var result:JSONObject?=null
                    for(attempt in 0..2){
                        try{result=request("/api/uploads/$id/chunk","POST",payload);break}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(e:Exception){if(attempt==2)throw e;kotlinx.coroutines.delay((attempt+1)*1000L)}
                    }
                    val confirmed=result!!.getLong("offset")
                    if(confirmed<offset+n || confirmed>temporary.length())throw ApiException("invalid_upload_offset")
                    offset=confirmed;withContext(Dispatchers.Main){progress(offset.toFloat()/temporary.length())}
                }
            }
            currentCoroutineContext().ensureActive()
            var result=request("/api/uploads/$id/finish","POST",JSONObject())
            var waits=0
            while(result.optBoolean("processing") && waits++ < 300) {
                kotlinx.coroutines.delay(3000)
                result=request("/api/uploads/$id/finish","POST",JSONObject())
            }
            if(!result.has("id"))throw ApiException("processing_pending")
            preferences.edit().remove(pendingKey).apply()
            result
        }finally{temporary.delete()}
    }

    suspend fun restoreSession(): Boolean = withContext(Dispatchers.IO) {
        token = sessionStore?.read()
        sessionSaved = token != null
        token != null
    }
    suspend fun forgetSession() = withContext(Dispatchers.IO) { setSession(null) }
    suspend fun requireSimpleRegistration() {
        if (request("/health/").optInt("registration_version") < 6) throw ApiException("server_update_required")
    }
    @Synchronized private fun setSession(value: String?) {
        token = value
        sessionSaved = false
        try {
            if (value == null) sessionStore?.clear()
            else if (sessionStore != null) { sessionStore.write(value); sessionSaved = true }
        } catch (_: Exception) { /* A keystore failure must not turn a successful login into a failed one. */ }
    }

    @Synchronized private fun invalidateSession(expected: String?) { if (token == expected) setSession(null) }

    suspend fun request(path: String, method: String = "GET", body: JSONObject? = null, expectedToken: String? = null): JSONObject = withContext(Dispatchers.IO) {
        require(path.startsWith("/api/") || path == "/health/")
        fixtureRequest?.let { return@withContext it(path, method, body) }
        val requestToken = token
        if(expectedToken!=null && requestToken!=expectedToken) throw ApiException("session_changed")
        val connection = URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = if (path == "/api/upload" || path.startsWith("/api/uploads") || path in setOf("/api/reels","/api/services","/api/paid-posts","/api/me") && method != "GET") 90000 else 15000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-Relaxia-Version-Code", com.example.BuildConfig.VERSION_CODE.toString())
            requestToken?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            // Invalidating the exact failed session must not depend on the
            // proxy supplying a small, valid JSON error body.
            if (status == 401) invalidateSession(requestToken)
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val json = readApiResponseJson(stream, status)
            if (status !in 200..299) {
                throw ApiException(httpApiErrorCode(path, status, json.optString("error", "server_error_$status")))
            }
            if (path == "/api/login" || path == "/api/register") setSession(json.getString("token"))
            if (path == "/api/logout") invalidateSession(requestToken)
            json
        } finally { connection.disconnect() }
    }
}
