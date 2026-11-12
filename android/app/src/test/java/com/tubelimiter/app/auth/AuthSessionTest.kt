package com.tubelimiter.app.auth

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.startup.InitializationProvider
import com.russhwolf.settings.SettingsInitializer
import com.sun.net.httpserver.HttpServer
import com.tubelimiter.app.data.AppSettings
import com.tubelimiter.app.data.AppState
import com.tubelimiter.app.sync.SyncRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.SettingsSessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.URLProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuthSessionTest {

    @Test
    @OptIn(SupabaseInternal::class)
    fun `login and rotated session survive activity recreation and reach the monitor`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        // Start with the saved session that both the screen and monitor load on app startup.
        SettingsInitializer().create(context)
        SettingsSessionManager(
            key = "sb-${SUPABASE_URL.substringAfter("//").removeSuffix("/").replace('/', '-').replace('.', '-')}-session",
        ).saveSession(session("first"))
        val monitor = AuthRepository(context)
        val activity = AuthRepository(context)
        val clients = mutableSetOf(clientOf(monitor), clientOf(activity))
        val requests = AtomicInteger()
        val body = AtomicReference<String>()
        val authorization = AtomicReference<String>()
        val serverUsage = AtomicLong()
        val failUsage = AtomicBoolean(false)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/rest/v1/rpc/increment_daily_usage") { exchange ->
                requests.incrementAndGet()
                val payload = exchange.requestBody.bufferedReader().use { it.readText() }
                body.set(payload)
                authorization.set(exchange.requestHeaders.getFirst("Authorization"))
                val delta = Json.parseToJsonElement(payload).jsonObject["p_usage_delta_ms"]!!.jsonPrimitive.content.toLong()
                val failed = failUsage.get()
                val usage = if (failed) serverUsage.get() else serverUsage.addAndGet(delta)
                val response = if (failed) {
                    """{"message":"offline","code":"503"}"""
                } else {
                    """[{"usage_ms":$usage,"shorts_ms":0,"emergency_ms":0,"emergency_uses":0}]"""
                }
                    .toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(if (failed) 503 else 200, response.size.toLong())
                exchange.responseBody.use { it.write(response) }
            }
            start()
        }
        clientOf(monitor).httpClient.httpClient.plugin(HttpSend).intercept { request ->
            request.url.protocol = URLProtocol.HTTP
            request.url.host = "127.0.0.1"
            request.url.port = server.address.port
            request.headers.remove("apikey")
            execute(request)
        }
        try {
            withTimeout(5_000) { clients.forEach { it.auth.awaitInitialization() } }
            assertEquals("user-1", monitor.currentUserIdOrNull())
            assertEquals("user-1", monitor.account.first().userId)

            clientOf(activity).auth.importSession(session("rotated"), autoRefresh = false)
            val reopened = AuthRepository(context)
            clients.add(clientOf(reopened))
            withTimeout(5_000) { clientOf(reopened).auth.awaitInitialization() }
            assertEquals("user-1", reopened.currentUserIdOrNull())

            // An existing monitor must use the rotated token, never its old storage snapshot.
            assertEquals("rotated", clientOf(monitor).auth.currentSessionOrNull()?.refreshToken)

            assertEquals("rotated", clientOf(activity).auth.currentSessionOrNull()?.refreshToken)
            assertEquals("user-1", activity.account.first().userId)

            // The foreground monitor keeps syncing while the user watches YouTube in another
            // app. Moving this app to the background must not make its auth guard see no user.
            Robolectric.buildContentProvider(InitializationProvider::class.java).create()
            val lifecycle = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry
            lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            clientOf(activity).auth.startAutoRefreshForCurrentSession()
            shadowOf(Looper.getMainLooper()).idle()
            lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            withTimeoutOrNull(500) {
                clientOf(activity).auth.sessionStatus.first { it is SessionStatus.Initializing }
            }
            val sync = SyncRepository(monitor, AppSettings(context), AppState(context))
            val total = sync.syncDailyUsage("2026-10-04", usageDeltaMs = 45_000)
            assertEquals("Background usage must reach the server", 45_000L, total?.usageMs)
            assertEquals(1, requests.get())
            assertEquals("Bearer test-access-token", authorization.get())
            assertTrue(clientOf(monitor).auth.isAutoRefreshRunning)
            val params = Json.parseToJsonElement(body.get()).jsonObject
            assertEquals("2026-10-04", params["p_date"]?.jsonPrimitive?.content)
            assertEquals("45000", params["p_usage_delta_ms"]?.jsonPrimitive?.content)
            assertEquals("user-1", monitor.currentUserIdOrNull())
            assertEquals("rotated", clientOf(monitor).auth.currentSessionOrNull()?.refreshToken)

            // The UI and service own different repositories. Both must share the full
            // read/RPC/marker transaction, including when an older reading waits in line.
            val stateStore = AppState(context)
            stateStore.recordDailyUsageSync("2026-10-04", 45_000, 45_000, atMillis = 1000)
            val screenSync = SyncRepository(activity, AppSettings(context), stateStore)
            listOf(
                async(Dispatchers.Default) { sync.syncCurrentUsage("2026-10-04", 90_000) },
                async(Dispatchers.Default) { screenSync.syncCurrentUsage("2026-10-04", 60_000) },
            ).awaitAll()
            assertEquals("Overlapping requests must not upload the same interval twice", 90_000L, serverUsage.get())
            assertEquals(90_000L, stateStore.state.first().dailyUsageSyncedMillis)
            val lastUsageSuccess = stateStore.state.first().lastUsageSyncSuccessAtMillis
            assertTrue(lastUsageSuccess != null && lastUsageSuccess > 1000)
            stateStore.recordSyncSuccess(999_999_999)
            assertEquals(lastUsageSuccess, stateStore.state.first().lastUsageSyncSuccessAtMillis)

            failUsage.set(true)
            assertNull(screenSync.syncCurrentUsage("2026-10-04", 100_000))
            assertEquals(90_000L, stateStore.state.first().dailyUsageSyncedMillis)
            assertEquals(lastUsageSuccess, stateStore.state.first().lastUsageSyncSuccessAtMillis)
            failUsage.set(false)
            assertEquals(100_000L, screenSync.syncCurrentUsage("2026-10-04", 100_000)?.usageMs)
            val beforeOldDay = requests.get()
            assertNull(screenSync.syncCurrentUsage("2026-10-03", 50_000))
            assertEquals("An old queued reading must not rewind the daily marker", beforeOldDay, requests.get())
            val requestsBeforeSignOut = requests.get()

            // Clearing a revoked session or signing out must reach every existing consumer.
            clientOf(reopened).auth.clearSession()
            assertNull(monitor.currentUserIdOrNull())
            assertFalse(activity.account.first().signedIn)
            assertNull(sync.syncDailyUsage("2026-10-04", usageDeltaMs = 1_000))
            assertEquals("Signed-out clients must not upload usage", requestsBeforeSignOut, requests.get())

            // A fresh sign-in reaches the already-running service without restarting it.
            clientOf(reopened).auth.importSession(session("signed-in-again"), autoRefresh = false)
            assertEquals("user-1", monitor.currentUserIdOrNull())
            assertEquals("signed-in-again", clientOf(activity).auth.currentSessionOrNull()?.refreshToken)
            assertEquals("signed-in-again", clientOf(reopened).auth.sessionManager.loadSession().refreshToken)
        } finally {
            server.stop(0)
            clients.forEach {
                it.auth.clearSession()
                it.close()
            }
        }
    }

    private fun session(refreshToken: String) = UserSession(
        accessToken = "test-access-token",
        refreshToken = refreshToken,
        expiresIn = 3600,
        tokenType = "bearer",
        user = UserInfo(aud = "authenticated", id = "user-1", email = "user@example.com"),
    )

    // Keep SDK access confined to tests; production consumers use the repository's API.
    private fun clientOf(repository: AuthRepository): SupabaseClient =
        AuthRepository::class.java.getDeclaredField("client").apply { isAccessible = true }
            .get(repository) as SupabaseClient
}
