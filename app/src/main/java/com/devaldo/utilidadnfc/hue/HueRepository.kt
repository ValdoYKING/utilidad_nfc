package com.devaldo.utilidadnfc.hue

import com.devaldo.utilidadnfc.nfc.HueActionCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class HueLight(
    val id: String,
    val name: String,
    val isOn: Boolean
)

object HueRepository {
    private const val USERNAME = "YCvugMtDc-bgrZ5LWjP4lnYyWoG0t4Thjp8cs5JH"
    const val FOQUITO_ID = "e049b5f5-0fe1-46cd-929f-0c13b553c28a"

    private val unsafeOkHttpClient: OkHttpClient by lazy {
        try {
            val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            })

            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, trustAllCerts, SecureRandom())
            val sslSocketFactory = sslContext.socketFactory

            OkHttpClient.Builder()
                .sslSocketFactory(sslSocketFactory, trustAllCerts[0] as X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        } catch (e: Exception) {
            OkHttpClient()
        }
    }

    /**
     * Traduce errores de red a mensajes accionables. El caso mas comun en Android 17
     * es el SocketTimeoutException provocado por la ausencia del permiso de red local.
     */
    private fun describeError(e: Exception): Exception {
        val raw = e.localizedMessage ?: e.message ?: "Error desconocido"
        val isTimeout = e is java.net.SocketTimeoutException ||
            raw.contains("SocketTimeoutException", ignoreCase = true) ||
            raw.contains("failed to connect", ignoreCase = true)
        val message = if (isTimeout) {
            "No se pudo conectar al Bridge ($raw). Causas habituales: " +
                "(1) falta el permiso ACCESS_LOCAL_NETWORK (Android 17+), " +
                "(2) el telefono esta en otra red WiFi que el Bridge, " +
                "(3) la IP del Bridge cambio."
        } else {
            raw
        }
        return Exception("${e.javaClass.simpleName}: $message")
    }

    suspend fun getLights(bridgeIp: String): Result<List<HueLight>> = withContext(Dispatchers.IO) {
        try {
            val cleanIp = bridgeIp.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
            val url = "https://$cleanIp/clip/v2/resource/light"

            val request = Request.Builder()
                .url(url)
                .addHeader("hue-application-key", USERNAME)
                .get()
                .build()

            unsafeOkHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: "{}"
                    val jsonObject = JSONObject(bodyString)
                    val dataArray = jsonObject.optJSONArray("data") ?: JSONArray()
                    val lights = mutableListOf<HueLight>()
                    for (i in 0 until dataArray.length()) {
                        val obj = dataArray.getJSONObject(i)
                        val id = obj.optString("id")
                        val metadata = obj.optJSONObject("metadata")
                        val name = metadata?.optString("name") ?: "Foco ${i + 1}"
                        val onObj = obj.optJSONObject("on")
                        val isOn = onObj?.optBoolean("on", false) ?: false
                        lights.add(HueLight(id, name, isOn))
                    }
                    Result.success(lights)
                } else {
                    val errorBody = response.body?.string() ?: ""
                    Result.failure(Exception("HTTP ${response.code}: $errorBody"))
                }
            }
        } catch (e: Exception) {
            Result.failure(describeError(e))
        }
    }

    suspend fun setLightState(bridgeIp: String, lightId: String, turnOn: Boolean): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanIp = bridgeIp.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
            val url = "https://$cleanIp/clip/v2/resource/light/$lightId"

            val jsonBody = "{\"on\": {\"on\": $turnOn}}"
            val body = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(url)
                .addHeader("hue-application-key", USERNAME)
                .put(body)
                .build()

            unsafeOkHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(response.body?.string() ?: "Success")
                } else {
                    val errorBody = response.body?.string() ?: ""
                    Result.failure(Exception("HTTP ${response.code}: $errorBody"))
                }
            }
        } catch (e: Exception) {
            Result.failure(describeError(e))
        }
    }

    /**
     * Lee el estado actual (encendido/apagado) de un foco concreto.
     */
    suspend fun getLightState(bridgeIp: String, lightId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val cleanIp = bridgeIp.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
            val request = Request.Builder()
                .url("https://$cleanIp/clip/v2/resource/light/$lightId")
                .addHeader("hue-application-key", USERNAME)
                .get()
                .build()

            unsafeOkHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string() ?: "{}"
                    // La API v2 responde: {"errors":[],"data":[{"on":{"on":true}}]}
                    // El campo "on" vive dentro del array "data", no en la raiz.
                    val json = JSONObject(bodyString)
                    val firstData = json.optJSONArray("data")?.optJSONObject(0)
                    if (firstData == null) {
                        Result.failure(Exception("El Bridge no devolvio datos para el foco $lightId"))
                    } else {
                        val onObj = firstData.optJSONObject("on")
                        if (onObj == null) {
                            Result.failure(Exception("El foco $lightId no reporta estado de encendido"))
                        } else {
                            Result.success(onObj.optBoolean("on", false))
                        }
                    }
                } else {
                    Result.failure(Exception("HTTP ${response.code}: ${response.body?.string() ?: ""}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(describeError(e))
        }
    }

    /**
     * Invierte el estado del foco: si esta encendido lo apaga y viceversa.
     * Devuelve el estado final aplicado.
     */
    suspend fun toggleLight(bridgeIp: String, lightId: String): Result<Boolean> {
        val current = getLightState(bridgeIp, lightId)
        val currentState = current.getOrElse { return Result.failure(it) }
        val newState = !currentState
        val res = setLightState(bridgeIp, lightId, newState)
        return res.map { newState }
    }

    /**
     * Ejecuta un comando leido de una etiqueta NFC.
     * Devuelve el estado final del foco.
     */
    suspend fun executeCommand(bridgeIp: String, command: HueActionCommand): Result<Boolean> =
        when (command.action) {
            HueActionCommand.Action.ON -> setLightState(bridgeIp, command.lightId, true).map { true }
            HueActionCommand.Action.OFF -> setLightState(bridgeIp, command.lightId, false).map { false }
            HueActionCommand.Action.TOGGLE -> toggleLight(bridgeIp, command.lightId)
        }
}
