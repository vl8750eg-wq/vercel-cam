package com.example.vercel

import android.util.Base64
import com.example.model.AppLanguage
import com.example.model.VercelDeployStatus
import com.example.model.VercelHealthStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class FrameUploadResult(
    val seq: Int,
    val activeViewers: Int,
    val latencyMs: Long,
    val mode: String
)

class VercelApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun pingFrameApi(
        baseUrl: String,
        language: AppLanguage = AppLanguage.EN
    ): VercelHealthStatus = withContext(Dispatchers.IO) {
        val isRu = language == AppLanguage.RU
        val normalized = normalizeUrl(baseUrl)
            ?: return@withContext VercelHealthStatus.Error(
                if (isRu) "Укажите корректный URL (https://...vercel.app)"
                else "Enter a valid URL (https://...vercel.app)"
            )

        val start = System.currentTimeMillis()
        val request = Request.Builder()
            .url("$normalized/api/frame?ping=1")
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use VercelHealthStatus.Error(
                        if (isRu) "HTTP ${response.code}: проверьте деплой /api/frame"
                        else "HTTP ${response.code}: verify /api/frame deployment"
                    )
                }
                val json = JSONObject(bodyStr)
                if (json.optBoolean("ok", false)) {
                    val mode = json.optString("mode", "vercel-hobby")
                    VercelHealthStatus.Reachable(latencyMs = elapsed, mode = mode)
                } else {
                    VercelHealthStatus.Error(
                        if (isRu) "Неожиданный ответ API" else "Unexpected API response"
                    )
                }
            }
        }.getOrElse { ex ->
            VercelHealthStatus.Error(
                ex.message ?: if (isRu) "Ошибка сети" else "Network error"
            )
        }
    }

    suspend fun uploadFrame(
        baseUrl: String,
        roomId: String,
        pin: String,
        cameraName: String,
        seq: Int,
        width: Int,
        height: Int,
        intervalSec: Float,
        modeTag: String,
        jpegBytes: ByteArray
    ): Result<FrameUploadResult> = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(baseUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Vercel site URL is not set"))

        val base64Image = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = JSONObject().apply {
            put("room", roomId)
            put("pin", pin)
            put("cameraName", cameraName)
            put("seq", seq)
            put("width", width)
            put("height", height)
            put("intervalSec", intervalSec.toDouble())
            put("modeTag", modeTag)
            put("imageBase64", base64Image)
        }.toString()

        val start = System.currentTimeMillis()
        val request = Request.Builder()
            .url("$normalized/api/frame")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        runCatching {
            client.newCall(request).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Vercel API ${resp.code}: $bodyStr")
                }
                val json = JSONObject(bodyStr)
                FrameUploadResult(
                    seq = json.optInt("seq", seq),
                    activeViewers = json.optInt("activeViewers", 0),
                    latencyMs = elapsed,
                    mode = json.optString("mode", "vercel-memory")
                )
            }
        }
    }

    suspend fun deleteRoom(baseUrl: String, roomId: String) = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(baseUrl) ?: return@withContext
        val encodedRoom = URLEncoder.encode(roomId, "UTF-8")
        val request = Request.Builder()
            .url("$normalized/api/frame?room=$encodedRoom")
            .delete()
            .build()
        runCatching { client.newCall(request).execute().close() }
    }

    suspend fun deployToFreeVercel(
        token: String,
        projectName: String,
        language: AppLanguage = AppLanguage.EN,
        onProgress: (VercelDeployStatus) -> Unit
    ): VercelDeployStatus = withContext(Dispatchers.IO) {
        val isRu = language == AppLanguage.RU
        val cleanToken = token.trim()
        val cleanName = projectName.trim().lowercase()
            .replace(Regex("[^a-z0-9-]"), "-")
            .trim('-')
            .ifBlank { "vercel-cam" }

        if (cleanToken.isBlank()) {
            return@withContext VercelDeployStatus.Error(
                if (isRu) "Введите Personal Access Token от вашего бесплатного аккаунта Vercel"
                else "Enter a Personal Access Token from your free Vercel account"
            )
        }

        onProgress(
            VercelDeployStatus.Deploying(
                if (isRu) "Загрузка шаблона vercel-cam на Vercel Hobby..."
                else "Uploading vercel-cam template to Vercel Hobby..."
            )
        )

        val filesJson = JSONArray()
        for (tpl in VercelTemplateGenerator.getDeployableFiles()) {
            filesJson.put(
                JSONObject().apply {
                    put("file", tpl.path)
                    put("data", tpl.content)
                }
            )
        }

        val bodyJson = JSONObject().apply {
            put("name", cleanName)
            put("files", filesJson)
            put("target", "production")
            put(
                "projectSettings",
                JSONObject().apply {
                    put("framework", JSONObject.NULL)
                }
            )
        }.toString()

        val createRequest = Request.Builder()
            .url("https://api.vercel.com/v13/deployments")
            .header("Authorization", "Bearer $cleanToken")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()

        val created = runCatching {
            client.newCall(createRequest).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull()
                    return@use Result.failure<JSONObject>(
                        IllegalStateException(msg ?: "Vercel API error (${resp.code})")
                    )
                }
                Result.success(JSONObject(raw))
            }
        }.getOrElse {
            return@withContext VercelDeployStatus.Error(
                it.message ?: if (isRu) "Ошибка сети при деплое" else "Network error during deploy"
            )
        }.getOrElse {
            return@withContext VercelDeployStatus.Error(
                it.message ?: if (isRu) "Ошибка деплоя" else "Deploy failed"
            )
        }

        val deploymentId = created.optString("id", "")
        val initialUrl = created.optString("url", "")
        val inspectorUrl = created.optString("inspectorUrl", "")

        if (deploymentId.isBlank()) {
            return@withContext VercelDeployStatus.Error(
                if (isRu) "Vercel не вернул ID деплоя" else "Vercel did not return a deployment ID"
            )
        }

        onProgress(
            VercelDeployStatus.Deploying(
                if (isRu) "Сборка проекта на бесплатном Vercel..."
                else "Building project on free Vercel..."
            )
        )

        repeat(18) {
            delay(2000)
            val statusReq = Request.Builder()
                .url("https://api.vercel.com/v13/deployments/$deploymentId")
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()

            val pollResult = runCatching {
                client.newCall(statusReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    JSONObject(resp.body?.string().orEmpty())
                }
            }.getOrNull()

            if (pollResult != null) {
                val readyState = pollResult.optString("readyState", "")
                val aliasArray = pollResult.optJSONArray("alias")
                val preferredHost = if (aliasArray != null && aliasArray.length() > 0) {
                    aliasArray.optString(0)
                } else {
                    pollResult.optString("url", initialUrl)
                }
                val finalUrl = if (preferredHost.startsWith("http")) {
                    preferredHost
                } else {
                    "https://$preferredHost"
                }

                when (readyState) {
                    "READY" -> {
                        return@withContext VercelDeployStatus.Ready(
                            deploymentUrl = finalUrl,
                            inspectorUrl = inspectorUrl
                        )
                    }
                    "ERROR", "CANCELED" -> {
                        return@withContext VercelDeployStatus.Error(
                            if (isRu) "Сборка завершилась со статусом: $readyState"
                            else "Build finished with status: $readyState"
                        )
                    }
                    else -> {
                        onProgress(
                            VercelDeployStatus.Deploying(
                                if (isRu) "Статус Vercel: $readyState..."
                                else "Vercel status: $readyState..."
                            )
                        )
                    }
                }
            }
        }

        val fallbackUrl = if (initialUrl.isNotBlank()) "https://$initialUrl" else "https://$cleanName.vercel.app"
        VercelDeployStatus.Ready(
            deploymentUrl = fallbackUrl,
            inspectorUrl = inspectorUrl
        )
    }

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return if (withScheme.contains(".")) withScheme else null
    }
}
