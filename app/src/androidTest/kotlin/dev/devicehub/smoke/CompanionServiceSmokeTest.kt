package dev.devicehub.smoke

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.devicehub.MainActivity
import dev.devicehub.companion.server.CompanionService
import dev.devicehub.link.LinkContract
import dev.devicehub.link.LinkInfo
import dev.devicehub.link.LinkJson
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test of the real companion server: the foreground service is declared correctly, Hilt
 * injects it, it binds a TCP port, and the HTTP pipeline answers over the network.
 *
 * The activity is opened first so the app is in the foreground, which is required to start a
 * `dataSync` foreground service on recent Android versions.
 *
 * Does not test pairing through the service (the PIN is delivered to the UI/notification, not to
 * HTTP) nor file reception; those paths are covered by the JVM router tests.
 */
@RunWith(AndroidJUnit4::class)
class CompanionServiceSmokeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun companionServiceServesInfoHealthAndRefusesAnonymousUploads() {
        val port = freePort()
        val intent = Intent(context, CompanionService::class.java)
            .putExtra(CompanionService.EXTRA_PORT, port)

        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { failure ->
                        throw AssertionError(
                            "Le service compagnon n'a pas pu démarrer " +
                                "(${failure::class.java.simpleName}: ${failure.message}). " +
                                "Vérifiez que l'écran est déverrouillé et relancez le test.",
                            failure,
                        )
                    }

                val infoResponse = await("http://127.0.0.1:$port${LinkContract.PATH_INFO}")
                assertEquals(200, infoResponse.code)
                val info = LinkJson.decodeFromString(LinkInfo.serializer(), infoResponse.body)
                assertTrue("id du compagnon vide", info.id.isNotBlank())
                assertTrue("nom du compagnon vide", info.name.isNotBlank())
                assertEquals(LinkContract.PROTOCOL_VERSION, info.protocol)
                assertTrue("capacité files absente de ${info.capabilities}", "files" in info.capabilities)
                assertTrue("remote ne doit pas être annoncé", "remote" !in info.capabilities)

                val health = await("http://127.0.0.1:$port${LinkContract.PATH_HEALTH}")
                assertEquals(200, health.code)
                assertTrue(health.body.contains("\"ok\""))

                val anonymousUpload = await(
                    url = "http://127.0.0.1:$port${LinkContract.PATH_FILES}?name=smoke.txt",
                    method = "PUT",
                    body = "x",
                )
                assertEquals("un upload sans jeton doit être refusé", 401, anonymousUpload.code)
            } finally {
                context.stopService(intent)
            }
        }
    }

    private class Response(val code: Int, val body: String)

    private fun await(
        url: String,
        method: String = "GET",
        body: String? = null,
        timeoutMs: Long = 20_000,
    ): Response {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastError: Throwable? = null
        while (System.currentTimeMillis() < deadline) {
            val response = runCatching { call(url, method, body) }.getOrElse { failure ->
                lastError = failure
                null
            }
            if (response != null) return response
            Thread.sleep(250)
        }
        throw AssertionError("Le compagnon n'a pas répondu sur $url", lastError)
    }

    private fun call(url: String, method: String, body: String?): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 2_000
            readTimeout = 3_000
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "text/plain")
                outputStream.use { it.write(body.toByteArray()) }
            }
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
            Response(code, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
