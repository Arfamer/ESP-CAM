package com.ancher.vision.webrtc

import com.ancher.vision.domain.model.PeerInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

@Singleton
class HttpsOfferSignalingClient @Inject constructor() : SignalingClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Dev-only HTTPS client for local self-signed certs on aiortc server.
    // Uses HTTPS transport and avoids downgrading to plain HTTP.
    private val insecureHttpsClient: OkHttpClient by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustAll), SecureRandom())

        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun exchangeOffer(peerInfo: PeerInfo, offerSdp: String): Result<String> =
        runCatching {
            withContext(Dispatchers.IO) {
                doOfferRequest(peerInfo, offerSdp, useHttps = peerInfo.useHttpsOffer)
            }
        }

    override fun close() = Unit

    private fun doOfferRequest(peerInfo: PeerInfo, offerSdp: String, useHttps: Boolean): String {
        val scheme = if (useHttps) "https" else "http"
        val url = "$scheme://${peerInfo.hostAddress}:${peerInfo.signalingPort}${peerInfo.offerPath}"
        val requestBody = json.encodeToString(OfferRequest(sdp = offerSdp, type = "offer"))
            .toRequestBody(mediaType)

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .apply {
                if (peerInfo.authToken.isNotBlank()) {
                    header("Authorization", "Bearer ${peerInfo.authToken}")
                }
            }
            .build()

        val client = if (useHttps) insecureHttpsClient else httpClient
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Signaling server returned ${response.code}: ${response.message}")
            }
            val body = response.body?.string().orEmpty()
            val answer = json.decodeFromString<AnswerResponse>(body)
            require(answer.type.equals("answer", ignoreCase = true)) {
                "Unexpected SDP type: ${answer.type}"
            }
            return answer.sdp
        }
    }

    @Serializable
    private data class OfferRequest(
        val sdp: String,
        val type: String
    )

    @Serializable
    private data class AnswerResponse(
        val sdp: String,
        val type: String
    )
}
