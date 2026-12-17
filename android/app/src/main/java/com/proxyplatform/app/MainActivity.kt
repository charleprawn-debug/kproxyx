package com.proxyplatform.app

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class Product(
    val id: String,
    val name: String,
    val description: String,
    val protocol: String,
    val country: String,
    val city: String,
    val ipType: String,
    private val dailyAmount: Double,
    private val weeklyAmount: Double,
    private val monthlyAmount: Double,
    val featured: Boolean,
) {
    val daily: String get() = formatProductPrice(dailyAmount, tr("يوم", "day"))
    val weekly: String get() = formatProductPrice(weeklyAmount, tr("أسبوع", "week"))
    val monthly: String get() = formatProductPrice(monthlyAmount, tr("شهر", "month"))
}
internal data class MarketplaceProvider(val id: String, val number: Int, val name: String, val description: String)
internal data class ProxyPurchasePlan(val id: String, private val nameAr: String, val durationHours: Int, val price: Double, val serviceId: String = "", val providerPlanId: String = "", private val nameEn: String = nameAr) {
    val name: String get() = tr(nameAr, nameEn)
}
internal data class ProxyPurchaseLocation(
    val id: String,
    val countryCode: String,
    val country: String,
    val state: String,
    val provider: String,
    val protocols: Set<String>,
) {
    val label: String get() = listOf(country, state, provider).filter { it.isNotBlank() }.joinToString(" • ")
}
internal data class ProxyPurchaseOptions(val provider: String, val protocol: String, val plans: List<ProxyPurchasePlan>, val locations: List<ProxyPurchaseLocation>, val serviceId: String = "", val proxyType: String = "", val selectedPlanId: String = "")
internal data class RemoteProxy(val id: String, val protocol: String, val host: String, val port: Int, val username: String, val password: String, val status: String, val expiresAt: String, val location: String)
internal data class PurchasedProxy(val protocol: String, val host: String, val port: Int, val username: String, val password: String, val url: String, val expiresAt: String)
internal data class Profile(val email: String, val name: String, val role: String, val verified: Boolean)
internal data class Subscription(val status: String, val expires: String, val product: String, val protocol: String)
internal data class Plan(val id: String, val name: String, val description: String, private val price: Double, private val durationDays: Int, val features: Set<String>, val featured: Boolean, val freeClaimOnce: Boolean = false, val freeDurationMinutes: Int = 0) {
    val duration: String get() = tr("$durationDays يوم", "$durationDays days")
    val monthly: String get() = formatProductPrice(price, duration)
}
internal data class AppUpdateState(val required: Boolean, val message: String, val updateUrl: String)
internal data class Wallet(val balance: Double, val currency: String)
internal data class WalletTransaction(val amount: Double, val description: String, val type: String, val createdAt: String)
private data class LocalMessage(val ar: String, val en: String) {
    fun text(): String = tr(ar, en)
}
internal data class TopUpMethod(val code: String, val name: String, val currency: String, val network: String, val address: String, val minAmount: Double, val exchangeRate: Double, val instructions: String)
internal data class TopUpRequest(val id: String, val methodCode: String, val amount: Double, val currency: String, val expectedUsd: Double, val reference: String, val status: String, val createdAt: String)
internal data class FeatureAccess(val advanced: Boolean = false, val sim: Boolean = false, val vpn: Boolean = false, val mockLocation: Boolean = false, val broadcast: Boolean = false)
internal data class AppNotification(
    val id: String,
    val title: String,
    val message: String,
    val read: Boolean,
    val createdAt: String,
    val type: String = "",
)
internal data class SupportMessagesPage(
    val messages: List<AppNotification>,
    val unreadCount: Int,
    val hasMore: Boolean,
)
internal enum class Screen { SUBSCRIPTIONS, PROXY, BROADCAST, SIM, ADB, PROFILE, WALLET }

private val SuccessGreen = KunPalette.Success
private val SuccessGreenContainer = KunPalette.SuccessSoft
private val OnSuccessGreenContainer = Color(0xFF14624F)

@Composable private fun ProxyTheme(content: @Composable () -> Unit) = KUNTheme(content)

private fun formatProductPrice(value: Double, period: String): String {
    if (!value.isFinite() || value < 0.0) return ""
    val amount = java.text.NumberFormat.getNumberInstance(java.util.Locale.US).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
    }.format(value)
    return tr("$amount دولار / $period", "$amount USD / $period")
}

private class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("proxy_session", Context.MODE_PRIVATE)
    var accessToken: String? get() = prefs.getString("access_token", null); set(value) { prefs.edit().putString("access_token", value).apply() }
    var refreshToken: String? get() = prefs.getString("refresh_token", null); set(value) { prefs.edit().putString("refresh_token", value).apply() }
    var expiresAt: Long get() = prefs.getLong("expires_at", 0L); set(value) { prefs.edit().putLong("expires_at", value).apply() }
    fun clear() = prefs.edit().clear().apply()
}

internal class ApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val store = SessionStore(appContext)
    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 2, TimeUnit.MINUTES))
        // Purchases/settings writes must not be silently replayed by transport recovery.
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json".toMediaType()
    private val refreshLock = Any()
    private val sessionStateLock = Any()
    private data class ReadKey(val path: String, val language: Boolean, val session: String?)
    private val inFlightReads = InFlightReads<ReadKey, JSONObject>()

    /** Drop sockets that may still point at the stopped local advanced proxy. */
    fun resetNetworkConnections() {
        client.connectionPool.evictAll()
        client.cache?.evictAll()
    }

    private data class HttpResult(val code: Int, val body: JSONObject)

    private fun objectField(body: JSONObject, key: String): JSONObject {
        return when (val value = body.opt(key)) {
            is JSONObject -> value
            is String -> runCatching { JSONObject(value) }.getOrElse {
                throw IllegalStateException(tr("استجابة الخادم غير صالحة للحقل $key.", "The server response for field $key is invalid."))
            }
            else -> throw IllegalStateException(tr("استجابة الخادم لا تحتوي كائنًا صالحًا للحقل $key.", "The server response does not contain a valid object for field $key."))
        }
    }

    private fun arrayField(body: JSONObject, key: String): org.json.JSONArray {
        return when (val value = body.opt(key)) {
            is org.json.JSONArray -> value
            is String -> runCatching { org.json.JSONArray(value) }.getOrElse {
                throw IllegalStateException(tr("استجابة الخادم غير صالحة للقائمة $key.", "The server response for list $key is invalid."))
            }
            else -> throw IllegalStateException(tr("استجابة الخادم لا تحتوي قائمة صالحة للحقل $key.", "The server response does not contain a valid list for field $key."))
        }
    }

    private fun execute(path: String, method: String, body: JSONObject?, token: String?): HttpResult {
        return try {
            executeOnce(path, method, body, token)
        } catch (failure: java.io.IOException) {
            // An idle pooled socket can belong to the previous mobile/Wi-Fi
            // network. Only an idempotent read may retry once on a fresh socket.
            if (method != "GET") throw failure
            client.connectionPool.evictAll()
            executeOnce(path, method, body, token)
        }
    }

    private fun executeOnce(path: String, method: String, body: JSONObject?, token: String?): HttpResult {
        val builder = Request.Builder()
            .url(BuildConfig.API_BASE_URL.trimEnd('/') + path)
            .header("Accept", "application/json")
            .header("Accept-Language", if (AppLanguage.isArabic) "ar" else "en")
        token?.let { builder.header("Authorization", "Bearer $it") }
        if (body != null) builder.method(method, body.toString().toRequestBody(jsonType)) else builder.method(method, null)
        client.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            return HttpResult(response.code, if (raw.isBlank()) JSONObject() else JSONObject(raw))
        }
    }

    private fun saveSession(data: JSONObject) = synchronized(sessionStateLock) {
        store.accessToken = data.getString("accessToken")
        data.optString("refreshToken").takeIf { it.isNotBlank() }?.let { store.refreshToken = it }
        data.optLong("expiresAt", 0L).takeIf { it > 0L }?.let { store.expiresAt = it }
    }

    private fun refreshAccessToken(expectedAccessToken: String?): Boolean {
        synchronized(refreshLock) {
            val current = store.accessToken
            if (current.isNullOrBlank()) return false
            // Another request may have refreshed the token while this request waited.
            if (!expectedAccessToken.isNullOrBlank() && current != expectedAccessToken) return true
            val refreshToken = store.refreshToken?.takeIf { it.isNotBlank() } ?: return false
            return try {
                val result = execute("/auth/refresh", "POST", JSONObject().put("refreshToken", refreshToken), null)
                if (result.code !in 200..299) {
                    // A transient backend failure must not sign the user out.
                    if (result.code == 401 || result.code == 403) synchronized(sessionStateLock) {
                        if (store.accessToken == current) store.clear()
                    }
                    false
                } else {
                    synchronized(sessionStateLock) {
                        // Logout or another login may have happened during HTTP.
                        // Never resurrect or replace that newer session.
                        if (store.accessToken != current) false
                        else {
                            saveSession(result.body.getJSONObject("data"))
                            true
                        }
                    }
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun tokenNeedsRefresh(): Boolean = store.expiresAt > 0L &&
        store.expiresAt <= (System.currentTimeMillis() / 1000L) + 60L

    private fun request(path: String, method: String = "GET", body: JSONObject? = null): JSONObject =
        if (method == "GET") {
            inFlightReads.run(ReadKey(path, AppLanguage.isArabic, store.accessToken)) {
                requestUnshared(path, method, body)
            }
        } else requestUnshared(path, method, body)

    private fun requestUnshared(path: String, method: String, body: JSONObject?): JSONObject {
        AdvancedOperationLog.info(appContext, "HTTP $method $path — بيانات الاعتماد ومتن الطلب لا تُسجّل.")
        return try {
            if (!path.startsWith("/auth/") && tokenNeedsRefresh()) refreshAccessToken(store.accessToken)
            val firstToken = store.accessToken
            var result = execute(path, method, body, firstToken)
            if (result.code == 401 && !path.startsWith("/auth/") && refreshAccessToken(firstToken)) {
                result = execute(path, method, body, store.accessToken)
            }
            AdvancedOperationLog.info(appContext, "HTTP $method $path -> ${result.code}.")
            if (result.code !in 200..299) {
                AdvancedOperationLog.error(appContext, "HTTP request failed with status ${result.code}.")
                throw IllegalStateException(result.body.optJSONObject("error")?.optString("message") ?: tr("فشل الطلب (${result.code})", "Request failed (${result.code})"))
            }
            result.body
        } catch (failure: Exception) {
            AdvancedOperationLog.error(appContext, "HTTP $method $path exception: ${failure.javaClass.simpleName}.")
            throw failure
        }
    }
    fun login(email: String, password: String) { saveSession(request("/auth/login", "POST", JSONObject().put("email", email.trim()).put("password", password).put("deviceId", deviceRegistrationId())).getJSONObject("data")) }
    fun forgotPassword(email: String) { request("/auth/forgot-password", "POST", JSONObject().put("email", email.trim())) }
    fun deviceResetPassword(email: String, newPassword: String) { request("/auth/device-reset-password", "POST", JSONObject().put("email", email.trim()).put("newPassword", newPassword).put("deviceId", deviceRegistrationId())) }
    private fun deviceRegistrationId(): String {
        return Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty().trim()
    }
    fun register(email: String, password: String, name: String) {
        request("/auth/register", "POST", JSONObject().put("email", email.trim()).put("password", password).put("fullName", name.trim()).put("deviceId", deviceRegistrationId()))
    }
    fun supportTelegramUsername(): String {
        val result = execute("/support-settings", "GET", null, null)
        if (result.code !in 200..299) return "eng_Eyad_saleh"
        return result.body.optJSONObject("data")?.optString("telegramUsername", "eng_Eyad_saleh")?.removePrefix("@").orEmpty().ifBlank { "eng_Eyad_saleh" }
    }
    fun notifications(): List<AppNotification> {
        val result = request("/me/notifications").optJSONArray("data")?.let { rows ->
            (0 until rows.length()).map { i -> rows.getJSONObject(i).let { AppNotification(it.getString("id"), it.optString("title"), it.optString("message"), it.optBoolean("is_read"), it.optString("created_at"), it.optString("notification_type")) } }
        } ?: emptyList()
        showUnreadNotifications(result)
        return result
    }
    fun supportMessages(offset: Int, limit: Int = 50): SupportMessagesPage {
        val safeOffset = offset.coerceIn(0, 1_000_000)
        val safeLimit = limit.coerceIn(1, 100)
        val body = request("/me/support-messages?offset=$safeOffset&limit=$safeLimit")
        val rows = body.optJSONArray("data")
        val messages = if (rows == null) emptyList() else (0 until rows.length()).map { index ->
            rows.getJSONObject(index).let { item ->
                AppNotification(item.getString("id"), item.optString("title"), item.optString("message"), item.optBoolean("is_read", false), item.optString("created_at"), item.optString("notification_type"))
            }
        }
        return SupportMessagesPage(messages, body.optInt("unreadCount", 0).coerceAtLeast(0), body.optBoolean("hasMore", false))
    }
    private fun showUnreadNotifications(items: List<AppNotification>) {
        if (items.none { !it.read }) return
        runCatching {
            val channelId = "kuncloak_announcements"
            val manager = appContext.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
                NotificationChannel(channelId, tr("إعلانات Kun cloak", "Kun cloak announcements"), NotificationManager.IMPORTANCE_DEFAULT).apply { description = tr("رسائل الإدارة والإعلانات العامة", "Administration messages and public announcements") }
            )
            val prefs = appContext.getSharedPreferences("shown_app_notifications", Context.MODE_PRIVATE)
            items.filter { !it.read }.take(5).forEach { item ->
                if (!prefs.getBoolean(item.id, false)) {
                    val notification = android.app.Notification.Builder(appContext, channelId)
                        .setSmallIcon(R.drawable.ic_notification_transparent)
                        .setContentTitle(item.title.ifBlank { tr("إشعار من Kun cloak", "Kun cloak notification") })
                        .setContentText(item.message)
                        .setStyle(android.app.Notification.BigTextStyle().bigText(item.message))
                        .setAutoCancel(true)
                        .build()
                    manager.notify(item.id.hashCode(), notification)
                    prefs.edit().putBoolean(item.id, true).apply()
                }
            }
        }
    }
    fun markNotificationRead(id: String) { request("/me/notifications/$id/read", "PATCH", JSONObject()) }
    fun products(): List<Product> {
        val rows = request("/products").optJSONArray("data")
            ?: throw IllegalStateException(tr("استجابة السوق غير صالحة.", "Invalid marketplace response."))
        return (0 until rows.length()).map { index ->
            val item = rows.getJSONObject(index)
            val country = listOf(item.optString("country_name"), item.optString("country_code"))
                .map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" • ")
            Product(
                id = item.getString("id"),
                name = item.getString("name"),
                description = item.optString("description").trim(),
                protocol = item.optString("protocol").uppercase(),
                country = country,
                city = item.optString("city").trim(),
                ipType = item.optString("ip_type").trim(),
                dailyAmount = item.optDouble("price_daily", Double.NaN),
                weeklyAmount = item.optDouble("price_weekly", Double.NaN),
                monthlyAmount = item.optDouble("price_monthly", Double.NaN),
                featured = item.optBoolean("is_featured"),
            )
        }
    }
    fun marketplaceProviders(): List<MarketplaceProvider> {
        val a = request("/products/providers").getJSONArray("data")
        return (0 until a.length()).map { i -> val x = a.getJSONObject(i); MarketplaceProvider(x.getString("id"), x.optInt("number"), x.optString("name"), x.optString("description")) }
    }
    fun proxyPurchaseOptions(provider: String = "ezproxy", serviceId: String = "", planId: String = ""): ProxyPurchaseOptions {
        val enc = { value: String -> java.net.URLEncoder.encode(value, "UTF-8") }
        val query = "provider=${enc(provider)}&protocol=socks5" + (if (serviceId.isNotBlank()) "&serviceId=${enc(serviceId)}&planId=${enc(planId)}" else "")
        val x = request("/products/purchase-options?$query").getJSONObject("data")
        val plans = x.getJSONArray("plans").let { a -> (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            val translatedNames = p.optJSONObject("name")
            val plainName = (p.opt("name") as? String).orEmpty()
            val ar = translatedNames?.optString("ar").orEmpty().ifBlank { plainName.ifBlank { translatedNames?.optString("en").orEmpty().ifBlank { "خطة" } } }
            val en = translatedNames?.optString("en").orEmpty().ifBlank { plainName.ifBlank { translatedNames?.optString("ar").orEmpty().ifBlank { "Plan" } } }
            ProxyPurchasePlan(p.optString("id", p.optString("code")), ar, p.optInt("duration_hours"), p.optDouble("price"), p.optString("serviceId"), p.optString("providerPlanId"), en)
        } }
        val locations = x.getJSONArray("locations").let { a -> (0 until a.length()).map { i -> val l = a.getJSONObject(i); val c = l.optJSONObject("country"); val protocols = l.optJSONObject("protocols"); ProxyPurchaseLocation(l.optString("id"), l.optString("countryCode").ifBlank { l.optString("country_code") }.ifBlank { c?.optString("code").orEmpty() }.ifBlank { l.optString("country") }, c?.optString("name").orEmpty().ifBlank { l.optString("country") }, l.optString("state"), l.optString("isp"), setOf("http", "socks5").filter { protocols?.optBoolean(it, true) != false }.toSet()) } }
        return ProxyPurchaseOptions(x.optString("provider", provider), x.optString("protocol", "socks5"), plans, locations, x.optString("serviceId"), x.optString("proxyType"), x.optString("selectedPlanId"))
    }
    fun purchaseProxy(options: ProxyPurchaseOptions, plan: ProxyPurchasePlan, location: ProxyPurchaseLocation, username: String, password: String): PurchasedProxy {
        val body = JSONObject().put("clientRequestId", UUID.randomUUID().toString()).put("provider", options.provider).put("serviceId", options.serviceId).put("planId", if (plan.providerPlanId.isNotBlank()) plan.providerPlanId else plan.id).put("locationId", location.id).put("country", location.countryCode).put("protocol", options.protocol).put("username", username).put("password", password).put("periodMonths", 1).put("trafficGb", 1).put("rotation", -1)
        val x = request("/products/purchase-proxy", "POST", body).getJSONObject("data").getJSONObject("proxy")
        return PurchasedProxy(x.optString("protocol", options.protocol), x.getString("host"), x.getInt("port"), x.optString("username", username), x.optString("password", password), x.optString("url"), x.optString("expires_at"))
    }
    fun proxyQuote(options: ProxyPurchaseOptions, plan: ProxyPurchasePlan, location: ProxyPurchaseLocation): Double? {
        if (options.provider == "ezproxy") return plan.price
        val x = request("/products/purchase-quote", "POST", JSONObject().put("provider", options.provider).put("serviceId", options.serviceId).put("planId", if (plan.providerPlanId.isNotBlank()) plan.providerPlanId else plan.id).put("locationId", location.id).put("country", location.countryCode)).getJSONObject("data")
        return if (x.isNull("price")) null else x.optDouble("price", Double.NaN).takeIf { it.isFinite() }
    }
    fun proxies(): List<RemoteProxy> {
        val a = request("/me/proxies").getJSONArray("data")
        return (0 until a.length()).map { i -> val x = a.getJSONObject(i); val location = x.optJSONObject("location"); RemoteProxy(x.optString("id", x.optString("order_id")), x.optString("protocol", "socks5"), x.optString("host"), x.optInt("port"), x.optString("username"), x.optString("password"), x.optString("status", "active"), x.optString("expires_at"), listOf(location?.optJSONObject("country")?.optString("name"), location?.optString("state"), location?.optString("isp")).filter { !it.isNullOrBlank() }.joinToString(" • ")) }
    }
    fun profile(): Profile { val x = objectField(request("/me"), "data"); return Profile(x.optString("email"), x.optString("full_name", tr("بدون اسم", "No name")), x.optString("role", "user"), x.optBoolean("is_email_verified")) }
    fun subscriptions(): List<Subscription> { val a = arrayField(request("/me/subscriptions"), "data"); return (0 until a.length()).map { val x = a.getJSONObject(it); val p = x.optJSONObject("subscription_plans") ?: x.optJSONObject("proxy_products"); Subscription(x.optString("status"), x.optString("expires_at"), p?.optString("name", tr("الاشتراك", "Subscription")) ?: tr("الاشتراك", "Subscription"), p?.optString("protocol", tr("اشتراك", "Subscription")) ?: tr("اشتراك", "Subscription")) } }
    fun plans(): List<Plan> {
        val body = request("/me/subscription-plans")
        val raw = body.opt("data")
        val plans = when (raw) {
            is org.json.JSONArray -> raw
            is String -> runCatching { org.json.JSONArray(raw) }.getOrElse {
                throw IllegalStateException(tr("استجابة الباقات غير صالحة؛ أعد المحاولة بعد استعادة اتصال الشبكة.", "The plans response is invalid; try again after the network connection is restored."))
            }
            else -> throw IllegalStateException(tr("استجابة الباقات لا تحتوي قائمة صالحة.", "The plans response does not contain a valid list."))
        }
        return (0 until plans.length()).map { i ->
            val x = plans.getJSONObject(i)
            val flags = x.optJSONObject("feature_flags")
            val features = listOf("advanced", "sim", "vpn", "mock_location", "broadcast")
                .filter { flags?.optBoolean(it, false) == true }.toSet()
            Plan(
                x.getString("id"), x.optString("name"), x.optString("description"),
                x.optDouble("price", Double.NaN), x.optInt("duration_days", 30), features,
                x.optBoolean("is_featured"), x.optBoolean("free_claim_once"),
                x.optInt("free_duration_minutes", 0)
            )
        }
    }
    fun wallet(): Wallet { val x = objectField(request("/me/wallet"), "data"); return Wallet(x.optDouble("balance", 0.0), x.optString("currency", "USD")) }
    fun walletTransactions(): List<WalletTransaction> { val a = request("/me/wallet/transactions").getJSONArray("data"); return (0 until a.length()).map { val x = a.getJSONObject(it); WalletTransaction(x.optDouble("amount", 0.0), x.optString("description"), x.optString("transaction_type"), x.optString("created_at")) } }
    fun topUpMethods(): List<TopUpMethod> { val a = request("/me/wallet/top-up/methods").getJSONArray("data"); return (0 until a.length()).map { val x = a.getJSONObject(it); TopUpMethod(x.optString("code"), x.optString("name"), x.optString("currency"), x.optString("network"), x.optString("address"), x.optDouble("min_amount", 0.0), x.optDouble("exchange_rate", 1.0), x.optString("instructions")) } }
    fun topUpRequests(): List<TopUpRequest> { val a = request("/me/wallet/top-up/requests").getJSONArray("data"); return (0 until a.length()).map { val x = a.getJSONObject(it); TopUpRequest(x.optString("id"), x.optString("method_code"), x.optDouble("submitted_amount"), x.optString("submitted_currency"), x.optDouble("expected_usd"), x.optString("transaction_reference"), x.optString("status"), x.optString("created_at")) } }
    fun createTopUp(methodCode: String, amount: Double): TopUpRequest { val x = request("/me/wallet/top-up/requests", "POST", JSONObject().put("methodCode", methodCode).put("amount", amount)).getJSONObject("data"); return TopUpRequest(x.optString("id"), x.optString("method_code"), x.optDouble("submitted_amount"), x.optString("submitted_currency"), x.optDouble("expected_usd"), x.optString("transaction_reference"), x.optString("status"), x.optString("created_at")) }
    fun verifyTopUp(id: String, reference: String): TopUpRequest { val x = request("/me/wallet/top-up/requests/$id/verify", "POST", JSONObject().put("transactionReference", reference)).getJSONObject("data"); return TopUpRequest(x.optString("id"), x.optString("method_code"), x.optDouble("submitted_amount"), x.optString("submitted_currency"), x.optDouble("expected_usd"), x.optString("transaction_reference"), x.optString("status"), x.optString("created_at")) }
    fun featureAccess(): FeatureAccess { val x = objectField(request("/me/access"), "data"); return FeatureAccess(x.optBoolean("advanced"), x.optBoolean("sim"), x.optBoolean("vpn"), x.optBoolean("mock_location"), x.optBoolean("broadcast")) }
    fun checkForUpdate(): AppUpdateState {
        val result = execute("/app-update?versionCode=${BuildConfig.VERSION_CODE}", "GET", null, null)
        if (result.code !in 200..299) return AppUpdateState(false, "", "")
        val data = result.body.optJSONObject("data") ?: return AppUpdateState(false, "", "")
        return AppUpdateState(data.optBoolean("required"), data.optString("message"), data.optString("updateUrl"))
    }
    fun activatePlan(id: String) { request("/me/subscription-plans/$id/activate", "POST", JSONObject()) }
    fun savedProxies(): List<SavedProxy> {
        val a = request("/me/saved-proxies").getJSONArray("data")
        return (0 until a.length()).map { i -> val x = a.getJSONObject(i); SavedProxy(x.optString("id"), x.optString("name"), x.optString("protocol", "socks5"), x.optString("host"), x.optInt("port"), x.optBoolean("authenticationRequired"), x.optString("username"), x.optString("password"), x.optBoolean("selected")) }
    }
    fun saveSavedProxy(profile: SavedProxy): SavedProxy {
        val x = request("/me/saved-proxies", "POST", JSONObject().put("id", profile.id).put("name", profile.name).put("protocol", profile.protocol).put("host", profile.host).put("port", profile.port).put("authenticationRequired", profile.authenticationRequired).put("username", profile.username).put("password", profile.password)).getJSONObject("data")
        return SavedProxy(x.optString("id", profile.id), x.optString("name", profile.name), x.optString("protocol", profile.protocol), x.optString("host", profile.host), x.optInt("port", profile.port), x.optBoolean("authenticationRequired", profile.authenticationRequired), x.optString("username", profile.username), x.optString("password", profile.password), x.optBoolean("selected", true))
    }
    fun deleteSavedProxy(id: String) { request("/me/saved-proxies/$id", "DELETE") }
    fun selectSavedProxy(id: String) { request("/me/saved-proxies/$id/select", "POST", JSONObject()) }
    fun loggedIn() = store.accessToken != null
    fun logout() = synchronized(sessionStateLock) {
        store.clear()
        client.connectionPool.evictAll()
    }
}

internal class AppViewModel(internal val apiClient: ApiClient) : ViewModel() {
    var loggedIn by mutableStateOf(apiClient.loggedIn()); private set
    var updateCheckComplete by mutableStateOf(false); private set
    var updateRequired by mutableStateOf(false); private set
    var updateMessage by mutableStateOf(""); private set
    var updateUrl by mutableStateOf(""); private set
    var loading by mutableStateOf(false); private set
    private var rawError by mutableStateOf<String?>(null)
    private var localError by mutableStateOf<LocalMessage?>(null)
    var error: String?
        get() = localError?.text() ?: rawError
        private set(value) { localError = null; rawError = value }
    private fun showLocalError(ar: String, en: String) {
        rawError = null
        localError = LocalMessage(ar, en)
    }
    var supportTelegramUsername by mutableStateOf("eng_Eyad_saleh"); private set

    fun loadSupportSettings() = viewModelScope.launch(Dispatchers.IO) {
        supportTelegramUsername = runCatching { apiClient.supportTelegramUsername() }.getOrDefault("eng_Eyad_saleh")
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val result = runCatching { apiClient.checkForUpdate() }
                withContext(Dispatchers.Main) {
                    result.onSuccess { state -> updateRequired = state.required; updateMessage = state.message; updateUrl = state.updateUrl }
                    updateCheckComplete = true
                }
                delay(60_000L)
            }
        }
    }

    var products by mutableStateOf<List<Product>>(emptyList()); private set
    var productsLoading by mutableStateOf(false); private set
    var productsError by mutableStateOf<String?>(null); private set
    var marketplaceProviders by mutableStateOf<List<MarketplaceProvider>>(emptyList()); private set
    var marketplaceProvidersLoading by mutableStateOf(false); private set
    var marketplaceProvidersError by mutableStateOf<String?>(null); private set
    var selectedMarketplaceProvider by mutableStateOf("ezproxy"); private set
    var purchaseOptions by mutableStateOf<ProxyPurchaseOptions?>(null); private set
    var purchaseLoading by mutableStateOf(false); private set
    var purchaseError by mutableStateOf<String?>(null); private set
    var purchaseQuote by mutableStateOf<Double?>(null); private set
    var purchasedProxy by mutableStateOf<PurchasedProxy?>(null); private set
    var remoteProxies by mutableStateOf<List<RemoteProxy>>(emptyList()); private set
    var remoteProxiesLoading by mutableStateOf(false); private set
    var remoteProxiesError by mutableStateOf<String?>(null); private set

    var profile by mutableStateOf<Profile?>(null); private set
    var profileLoading by mutableStateOf(false); private set
    var profileError by mutableStateOf<String?>(null); private set

    var subscriptions by mutableStateOf<List<Subscription>>(emptyList()); private set
    var subscriptionsLoading by mutableStateOf(false); private set
    var subscriptionsError by mutableStateOf<String?>(null); private set
    var plans by mutableStateOf<List<Plan>>(emptyList()); private set
    var plansLoading by mutableStateOf(false); private set
    var plansError by mutableStateOf<String?>(null); private set
    var wallet by mutableStateOf<Wallet?>(null); private set
    var walletTransactions by mutableStateOf<List<WalletTransaction>>(emptyList()); private set
    var topUpMethods by mutableStateOf<List<TopUpMethod>>(emptyList()); private set
    var topUpRequests by mutableStateOf<List<TopUpRequest>>(emptyList()); private set
    var topUpLoading by mutableStateOf(false); private set
    var topUpError by mutableStateOf<String?>(null); private set
    var topUpCreated by mutableStateOf<TopUpRequest?>(null); private set
    var access by mutableStateOf(FeatureAccess()); private set
    var accessLoaded by mutableStateOf(false); private set
    var accessLoading by mutableStateOf(false); private set
    var accessError by mutableStateOf<String?>(null); private set
    var walletLoading by mutableStateOf(false); private set
    var walletError by mutableStateOf<String?>(null); private set
    var walletDetailsLoading by mutableStateOf(false); private set
    var walletDetailsError by mutableStateOf<String?>(null); private set
    var activatingPlanId by mutableStateOf<String?>(null); private set
    var activationError by mutableStateOf<String?>(null); private set
    var wirelessState by mutableStateOf(WirelessDebuggingManager.DebuggingState.NOT_PAIRED); private set
    var notifications by mutableStateOf<List<AppNotification>>(emptyList()); private set
    var supportMessages by mutableStateOf<List<AppNotification>>(emptyList()); private set
    var unreadSupportMessageCount by mutableStateOf(0); private set
    var supportMessagesLoading by mutableStateOf(false); private set
    var supportMessagesError by mutableStateOf<String?>(null); private set
    var supportMessagesHasMore by mutableStateOf(false); private set
    private val pendingNotificationReads = mutableSetOf<String>()
    fun loadNotifications() = viewModelScope.launch(Dispatchers.IO) { runCatching { apiClient.notifications() }.onSuccess { withContext(Dispatchers.Main) { notifications = it } } }
    fun loadSupportMessages(reset: Boolean = false) {
        if (supportMessagesLoading || (!reset && !supportMessagesHasMore)) return
        val offset = if (reset) 0 else supportMessages.size
        supportMessagesLoading = true
        supportMessagesError = null
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { apiClient.supportMessages(offset) }
            withContext(Dispatchers.Main) {
                supportMessagesLoading = false
                result.onSuccess { page ->
                    supportMessages = if (offset == 0) page.messages else (supportMessages + page.messages).distinctBy { it.id }
                    unreadSupportMessageCount = page.unreadCount
                    supportMessagesHasMore = page.hasMore
                }.onFailure { supportMessagesError = it.message ?: tr("تعذر تحميل رسائل الدعم.", "Could not load support messages.") }
            }
        }
    }
    fun markNotificationRead(id: String) {
        val known = notifications.firstOrNull { it.id == id } ?: supportMessages.firstOrNull { it.id == id }
        if (known?.read == true || !pendingNotificationReads.add(id)) return
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { apiClient.markNotificationRead(id) }
            withContext(Dispatchers.Main) {
                pendingNotificationReads.remove(id)
                if (result.isSuccess) {
                    notifications = notifications.map { if (it.id == id) it.copy(read = true) else it }
                    supportMessages = supportMessages.map { if (it.id == id) it.copy(read = true) else it }
                    if (known?.type == "admin_broadcast") unreadSupportMessageCount = (unreadSupportMessageCount - 1).coerceAtLeast(0)
                } else if (known?.type == "admin_broadcast") supportMessagesError = result.exceptionOrNull()?.message ?: tr("تعذر حفظ حالة قراءة الرسالة.", "Could not save the message read status.")
            }
        }
    }

    private var profileLoaded = false
    private var subscriptionsLoaded = false
    private var plansLoaded = false
    private var walletLoaded = false
    private var walletDetailsLoaded = false
    private var lastAccountRefreshAt = 0L
    private val purchaseOptionsRequest = LatestRequest()
    private val purchaseQuoteRequest = LatestRequest()
    private var purchaseInProgress = false
    private var accountRefreshQueued = false

    private fun drainAccountRefresh() {
        if (accountRefreshQueued && !plansLoading && !walletLoading && !accessLoading) {
            accountRefreshQueued = false
            loadPlansAndWallet(force = true)
        }
    }

    fun updateWirelessState(state: WirelessDebuggingManager.DebuggingState) {
        wirelessState = state
    }
    fun refreshAccountIfStale(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAccountRefreshAt < ACCOUNT_REFRESH_INTERVAL_MS) return
        lastAccountRefreshAt = now
        loadPlansAndWallet(force = true)
        loadSubscriptions(force = true)
        loadNotifications()
        loadSupportMessages(reset = true)
        if (profile != null) loadProfile(force = true)
        if (walletDetailsLoaded) loadWalletDetails(force = true)
    }

    fun login(email: String, password: String) {
        loading = true
        error = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                apiClient.login(email, password)
                withContext(Dispatchers.Main) {
                    loggedIn = true
                    loading = false
                }
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) {
                    if (failure.message == null) showLocalError("تعذر تسجيل الدخول. تحقق من بياناتك وحاول مجددًا.", "Could not sign in. Check your details and try again.") else error = failure.message
                    loading = false
                }
            }
        }
    }

    fun forgotPassword(email: String) {
        loading = true; error = null
        viewModelScope.launch(Dispatchers.IO) {
            try { apiClient.forgotPassword(email); withContext(Dispatchers.Main) { showLocalError("إذا كان البريد مسجلًا، سيصلك رابط آمن لإعادة تعيين كلمة المرور.", "If the email is registered, you will receive a secure password reset link.") } }
            catch (failure: Exception) { withContext(Dispatchers.Main) { if (failure.message == null) showLocalError("تعذر إرسال رابط الاستعادة.", "Could not send the recovery link.") else error = failure.message } }
            finally { withContext(Dispatchers.Main) { loading = false } }
        }
    }

    fun deviceResetPassword(email: String, newPassword: String) {
        loading = true; error = null
        viewModelScope.launch(Dispatchers.IO) {
            try { apiClient.deviceResetPassword(email, newPassword); withContext(Dispatchers.Main) { showLocalError("تم تغيير كلمة المرور بنجاح. استخدم كلمة المرور الجديدة لتسجيل الدخول.", "Password changed successfully. Use your new password to sign in.") } }
            catch (_: Exception) { withContext(Dispatchers.Main) { showLocalError("تعذر إكمال الاستعادة. تحقق من البيانات وحاول مجددًا.", "Could not complete recovery. Check your details and try again.") } }
            finally { withContext(Dispatchers.Main) { loading = false } }
        }
    }

    fun register(email: String, password: String, name: String, done: () -> Unit) {
        loading = true
        error = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                apiClient.register(email, password, name)
                withContext(Dispatchers.Main) {
                    loading = false
                    showLocalError("تم إنشاء الحساب. سجّل الدخول للمتابعة.", "Account created. Sign in to continue.")
                    done()
                }
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) {
                    if (failure.message == null) showLocalError("تعذر إنشاء الحساب. تحقق من البيانات وحاول مجددًا.", "Could not create an account. Check your details and try again.") else error = failure.message
                    loading = false
                }
            }
        }
    }

    fun loadMarketplaceProviders() = viewModelScope.launch {
        if (marketplaceProvidersLoading || marketplaceProviders.isNotEmpty()) return@launch
        marketplaceProvidersLoading = true; marketplaceProvidersError = null
        try { marketplaceProviders = withContext(Dispatchers.IO) { apiClient.marketplaceProviders() } }
        catch (failure: Exception) { marketplaceProvidersError = failure.message ?: tr("تعذر تحميل مزودي السوق.", "Could not load marketplace providers.") }
        finally { marketplaceProvidersLoading = false }
    }

    fun chooseMarketplaceProvider(provider: String) {
        if (purchaseInProgress) return
        purchaseOptionsRequest.next(); purchaseQuoteRequest.next()
        selectedMarketplaceProvider = provider; purchaseOptions = null; purchaseQuote = null; purchaseError = null
        purchaseLoading = false
    }
    // Proxy-Cheap locations are plan-specific. Reload the catalog for the exact
    // plan selected by the user instead of keeping the default plan's locations.
    fun loadPurchaseOptionsFor(provider: String, serviceId: String = "", planId: String = "") = viewModelScope.launch {
        val ticket = purchaseOptionsRequest.next()
        purchaseQuoteRequest.next()
        purchaseLoading = true; purchaseError = null; purchaseQuote = null; purchaseOptions = null
        try {
            val options = withContext(Dispatchers.IO) { apiClient.proxyPurchaseOptions(provider, serviceId, planId) }
            if (purchaseOptionsRequest.isCurrent(ticket)) purchaseOptions = options
        }
        catch (failure: Exception) { if (purchaseOptionsRequest.isCurrent(ticket)) purchaseError = failure.message ?: tr("تعذر تحميل خيارات الشراء.", "Could not load purchase options.") }
        finally { if (purchaseOptionsRequest.isCurrent(ticket)) purchaseLoading = false }
    }

    fun loadProxyQuote(options: ProxyPurchaseOptions, plan: ProxyPurchasePlan, location: ProxyPurchaseLocation) = viewModelScope.launch {
        val ticket = purchaseQuoteRequest.next()
        purchaseQuote = null
        try {
            val quote = withContext(Dispatchers.IO) { apiClient.proxyQuote(options, plan, location) }
            if (purchaseQuoteRequest.isCurrent(ticket)) purchaseQuote = quote
        }
        catch (failure: Exception) { if (purchaseQuoteRequest.isCurrent(ticket)) purchaseError = failure.message ?: tr("تعذر حساب السعر.", "Could not calculate the price.") }
    }

    fun loadPurchaseOptions() = viewModelScope.launch {
        if (purchaseOptions != null || purchaseLoading) return@launch
        val ticket = purchaseOptionsRequest.next()
        purchaseLoading = true; purchaseError = null
        try {
            val options = withContext(Dispatchers.IO) { apiClient.proxyPurchaseOptions(selectedMarketplaceProvider) }
            if (purchaseOptionsRequest.isCurrent(ticket)) purchaseOptions = options
        }
        catch (failure: Exception) { if (purchaseOptionsRequest.isCurrent(ticket)) purchaseError = failure.message ?: tr("تعذر تحميل خيارات الشراء.", "Could not load purchase options.") }
        finally { if (purchaseOptionsRequest.isCurrent(ticket)) purchaseLoading = false }
    }

    fun loadRemoteProxies() = viewModelScope.launch {
        if (remoteProxiesLoading) return@launch
        remoteProxiesLoading = true; remoteProxiesError = null
        try { remoteProxies = withContext(Dispatchers.IO) { apiClient.proxies() } }
        catch (failure: Exception) { remoteProxiesError = failure.message ?: tr("تعذر تحميل بروكسياتك.", "Could not load your proxies.") }
        finally { remoteProxiesLoading = false }
    }

    fun loadProducts() = viewModelScope.launch {
        if (productsLoading) return@launch
        productsLoading = true
        productsError = null
        try {
            products = withContext(Dispatchers.IO) { apiClient.products() }
        } catch (failure: Exception) {
            productsError = when {
                failure.message.orEmpty().contains("Could not load products", ignoreCase = true) ->
                    tr("خدمة السوق غير متاحة مؤقتًا. أعد المحاولة بعد قليل.", "The marketplace is temporarily unavailable. Try again shortly.")
                failure.message.orEmpty().contains("استجابة السوق", ignoreCase = true) ||
                    failure.message.orEmpty().contains("Invalid marketplace response", ignoreCase = true) ->
                    tr("وصل رد غير مكتمل من خدمة السوق. أعد المحاولة.", "The marketplace returned an incomplete response. Try again.")
                else -> tr("تعذر الاتصال بخدمة السوق. تحقق من الإنترنت ثم أعد المحاولة.", "Could not connect to the marketplace. Check your internet connection and try again.")
            }
        } finally {
            productsLoading = false
        }
    }

    fun confirmProxyPurchase(options: ProxyPurchaseOptions, plan: ProxyPurchasePlan, location: ProxyPurchaseLocation, username: String, password: String, onSuccess: (PurchasedProxy) -> Unit) = viewModelScope.launch {
        if (purchaseLoading || purchaseInProgress) return@launch
        purchaseInProgress = true
        purchaseLoading = true; purchaseError = null
        try {
            val result = withContext(Dispatchers.IO) { apiClient.purchaseProxy(options, plan, location, username, password) }
            purchasedProxy = result; purchaseOptions = null; onSuccess(result)
        } catch (failure: Exception) { purchaseError = failure.message ?: tr("تعذر إتمام شراء البروكسي.", "Could not complete the proxy purchase.") }
        finally { purchaseInProgress = false; purchaseLoading = false }
    }

    fun clearPurchaseError() { purchaseError = null }
    fun closePurchase() {
        purchaseOptionsRequest.next(); purchaseQuoteRequest.next()
        purchaseOptions = null; purchaseError = null; purchaseQuote = null; purchasedProxy = null
        if (!purchaseInProgress) purchaseLoading = false
    }

    fun loadProfile(force: Boolean = false) = viewModelScope.launch {
        if (profileLoading || (profileLoaded && !force)) return@launch
        profileLoading = true
        profileError = null
        try {
            profile = withContext(Dispatchers.IO) { apiClient.profile() }
            profileLoaded = true
        } catch (failure: Exception) {
            profileError = failure.message ?: tr("تعذر تحميل بيانات الحساب. أعد المحاولة.", "Could not load account details. Try again.")
        } finally {
            profileLoading = false
        }
    }

    fun loadSubscriptions(force: Boolean = false) = viewModelScope.launch {
        if (subscriptionsLoading || (subscriptionsLoaded && !force)) return@launch
        subscriptionsLoading = true
        subscriptionsError = null
        try {
            subscriptions = withContext(Dispatchers.IO) { apiClient.subscriptions() }
            subscriptionsLoaded = true
        } catch (failure: Exception) {
            subscriptionsError = failure.message ?: tr("تعذر تحميل الاشتراكات. أعد المحاولة.", "Could not load subscriptions. Try again.")
        } finally {
            subscriptionsLoading = false
        }
    }

    fun loadPlansAndWallet(force: Boolean = false) = viewModelScope.launch {
        // A refresh requested after a purchase must run AFTER an older read,
        // not be dropped or overwritten by its pre-purchase balance/access.
        if (force && (plansLoading || walletLoading || accessLoading)) {
            accountRefreshQueued = true
            return@launch
        }
        if (!force && plansLoaded && walletLoaded && accessLoaded) return@launch
        val shouldLoadPlans = !plansLoading && (!plansLoaded || force)
        val shouldLoadWallet = !walletLoading && (!walletLoaded || force)
        val shouldLoadAccess = !accessLoading && (!accessLoaded || force)
        if (shouldLoadPlans) plansLoading = true
        if (shouldLoadWallet) walletLoading = true
        if (shouldLoadAccess) accessLoading = true
        if (shouldLoadPlans) plansError = null
        if (shouldLoadWallet) walletError = null
        if (shouldLoadAccess) accessError = null
        supervisorScope {
            if (shouldLoadPlans) launch(Dispatchers.IO) {
                val result = runCatching { apiClient.plans() }
                withContext(Dispatchers.Main) {
                    result.onSuccess { plans = it; plansLoaded = true }
                        .onFailure { plansError = it.message ?: tr("تعذر تحميل الخطط.", "Could not load plans.") }
                    plansLoading = false
                }
            }
            if (shouldLoadWallet) launch(Dispatchers.IO) {
                val result = runCatching { apiClient.wallet() }
                withContext(Dispatchers.Main) {
                    result.onSuccess { wallet = it; walletLoaded = true }
                        .onFailure { walletError = it.message ?: tr("تعذر تحميل الرصيد.", "Could not load the balance.") }
                    walletLoading = false
                }
            }
            if (shouldLoadAccess) launch(Dispatchers.IO) {
                val result = runCatching { apiClient.featureAccess() }
                withContext(Dispatchers.Main) {
                    result.onSuccess { access = it; accessLoaded = true }
                        .onFailure { accessError = it.message ?: tr("تعذر التحقق من صلاحيات الحساب.", "Could not check account permissions.") }
                    accessLoading = false
                }
            }
        }
        drainAccountRefresh()
    }

    fun refreshAccess() = viewModelScope.launch {
        if (accessLoading) {
            accountRefreshQueued = true
            return@launch
        }
        accessLoading = true; accessError = null
        try {
            access = withContext(Dispatchers.IO) { apiClient.featureAccess() }
            accessLoaded = true
        } catch (failure: Exception) {
            accessError = failure.message ?: tr("تعذر التحقق من صلاحيات الحساب.", "Could not check account permissions.")
        } finally {
            accessLoading = false
            drainAccountRefresh()
        }
    }

    fun loadWalletDetails(force: Boolean = false) = viewModelScope.launch {
        if (walletDetailsLoading || (walletDetailsLoaded && !force)) return@launch
        walletDetailsLoading = true
        walletDetailsError = null
        try {
            val (transactionsResult, methodsResult, requestsResult) = withContext(Dispatchers.IO) {
                supervisorScope {
                    val transactionsCall = async { runCatching { apiClient.walletTransactions() } }
                    val methodsCall = async { runCatching { apiClient.topUpMethods() } }
                    val requestsCall = async { runCatching { apiClient.topUpRequests() } }
                    Triple(transactionsCall.await(), methodsCall.await(), requestsCall.await())
                }
            }
            transactionsResult.onSuccess { walletTransactions = it }
            methodsResult.onSuccess { topUpMethods = it }
            requestsResult.onSuccess { topUpRequests = it }
            walletDetailsLoaded = transactionsResult.isSuccess && methodsResult.isSuccess && requestsResult.isSuccess
            walletDetailsError = listOfNotNull(
                transactionsResult.exceptionOrNull()?.message,
                methodsResult.exceptionOrNull()?.message,
                requestsResult.exceptionOrNull()?.message,
            ).firstOrNull()
        } finally {
            walletDetailsLoading = false
        }
    }

    fun createTopUp(method: TopUpMethod, amount: Double) = viewModelScope.launch {
        topUpLoading = true; topUpError = null
        try {
            topUpCreated = withContext(Dispatchers.IO) { apiClient.createTopUp(method.code, amount) }
            loadWalletDetails(force = true)
        }
        catch (failure: Exception) { topUpError = failure.message ?: tr("تعذر إنشاء طلب الشحن.", "Could not create a top-up request.") }
        finally { topUpLoading = false }
    }

    fun verifyTopUp(request: TopUpRequest, reference: String, done: () -> Unit) = viewModelScope.launch {
        topUpLoading = true; topUpError = null
        try {
            withContext(Dispatchers.IO) { apiClient.verifyTopUp(request.id, reference) }
            topUpCreated = null
            loadWalletDetails(force = true)
            loadPlansAndWallet(force = true)
            done()
        }
        catch (failure: Exception) { topUpError = failure.message ?: tr("تعذر إرسال عملية التحقق.", "Could not submit verification.") }
        finally { topUpLoading = false }
    }

    fun clearTopUp() { topUpCreated = null; topUpError = null }

    fun activatePlan(plan: Plan) = viewModelScope.launch {
        if (activatingPlanId != null) return@launch
        activatingPlanId = plan.id
        activationError = null
        try {
            withContext(Dispatchers.IO) { apiClient.activatePlan(plan.id) }
            access = access.copy(
                advanced = access.advanced || "advanced" in plan.features,
                sim = access.sim || "sim" in plan.features,
                vpn = access.vpn || "vpn" in plan.features,
                mockLocation = access.mockLocation || "mock_location" in plan.features,
                broadcast = access.broadcast || "broadcast" in plan.features,
            )
            accessLoaded = true
            loadPlansAndWallet(force = true)
            loadSubscriptions(force = true)
        } catch (failure: Exception) {
            activationError = failure.message ?: tr("تعذر تفعيل الخطة. تحقق من رصيد المحفظة.", "Could not activate the plan. Check your wallet balance.")
        } finally {
            activatingPlanId = null
        }
    }

    fun logout() {
        viewModelScope.coroutineContext.cancelChildren()
        purchaseOptionsRequest.next(); purchaseQuoteRequest.next()
        accountRefreshQueued = false
        apiClient.logout()
        loggedIn = false
        products = emptyList()
        productsError = null
        remoteProxies = emptyList(); remoteProxiesError = null
        profile = null
        profileError = null
        subscriptions = emptyList()
        subscriptionsError = null
        plans = emptyList(); wallet = null; walletTransactions = emptyList(); topUpMethods = emptyList(); topUpRequests = emptyList(); topUpCreated = null; access = FeatureAccess(); plansError = null; topUpError = null
        profileLoaded = false
        subscriptionsLoaded = false
        plansLoaded = false
        walletLoaded = false
        walletDetailsLoaded = false
        lastAccountRefreshAt = 0L
        accessLoaded = false
        accessLoading = false
        accessError = null
        walletLoading = false
        walletError = null
        walletDetailsLoading = false
        plansLoading = false; subscriptionsLoading = false; profileLoading = false
        remoteProxiesLoading = false; productsLoading = false; supportMessagesLoading = false
        purchaseLoading = false; purchaseInProgress = false
        purchaseOptions = null; purchaseQuote = null; purchasedProxy = null
        walletDetailsError = null
        activationError = null
        activatingPlanId = null
        error = null
    }

    fun clearError() { error = null }

    private companion object {
        const val ACCOUNT_REFRESH_INTERVAL_MS = 5 * 60 * 1000L
    }
}

private class AppViewModelFactory(private val api: ApiClient) : androidx.lifecycle.ViewModelProvider.Factory { override fun <T : ViewModel> create(modelClass: Class<T>): T = AppViewModel(api) as T }

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val api = ApiClient(this)
        setContent { ProxyTheme { val vm: AppViewModel = viewModel(factory = AppViewModelFactory(api)); ProxyPlatformApp(vm) } }
    }
}

@Composable private fun ProxyPlatformApp(vm: AppViewModel) {
    var repairOpen by remember { mutableStateOf(false) }
    val isArabic = AppLanguage.isArabic
    CompositionLocalProvider(LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val targetDescription = tr("التبديل إلى الإنجليزية", "Switch to Arabic")
                    OutlinedButton(
                        onClick = { AppLanguage.isArabic = !isArabic },
                        modifier = Modifier.semantics { contentDescription = targetDescription },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    ) {
                        Text(if (isArabic) "English" else "العربية", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        !vm.updateCheckComplete -> UpdateCheckingScreen()
                        vm.updateRequired -> AppUpdateRequiredScreen(vm.updateMessage, vm.updateUrl)
                        vm.loggedIn -> MainShell(vm)
                        repairOpen -> AdbScreen(vm, PaddingValues(), recoveryMode = true, onBack = { repairOpen = false })
                        else -> AuthScreen(vm, onOpenRepair = { repairOpen = true })
                    }
                }
            }
        }
    }
}

@Composable private fun UpdateCheckingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(color = KunPalette.Primary)
            Text(tr("جارٍ التحقق من إصدار التطبيق…", "Checking the app version…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun AppUpdateRequiredScreen(message: String, updateUrl: String) {
    val context = LocalContext.current
    val fallbackUrl = "https://kuncloak.work.gd:10059/"
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr("يتطلب التطبيق تحديثًا", "App update required"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = KunPalette.Primary)
        Text(message.ifBlank { tr("يتوفر إصدار جديد من التطبيق. حدّث التطبيق للمتابعة.", "A new version of the app is available. Update the app to continue.") }, modifier = Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl.ifBlank { fallbackUrl }))) }, modifier = Modifier.fillMaxWidth().padding(top = 28.dp), shape = RoundedCornerShape(15.dp)) { Text(tr("تحديث التطبيق", "Update app"), fontWeight = FontWeight.Bold) }
    }
}
// ─────────────────────────────────────────────────────────────────────────────
// Proxy Screen — VPN and advanced local-proxy modes
// ─────────────────────────────────────────────────────────────────────────────

@Composable internal fun ProxyScreen(
    padding: PaddingValues,
    wirelessReady: Boolean,
    vpnAllowed: Boolean,
    advancedAllowed: Boolean,
    onGoToAdb: () -> Unit,
    api: ApiClient,
) {
    val context = LocalContext.current
    val locationController = remember { ProxyLocationController(context) }
    DisposableEffect(Unit) { onDispose { locationController.close() } }

    // "vpn" = recommended one-tap mode (single system dialog, no Shizuku).
    // "advanced" = original local-proxy mode for users who want no VPN icon.
    var mode by remember(vpnAllowed, advancedAllowed) {
        mutableStateOf(
            when {
                (ProxyLocalService.isRunning(context) || AdvancedSystemProxy.hasPendingRestore(context) ||
                    RootWebRtcController.hasPendingRestore(context)) && advancedAllowed -> "advanced"
                vpnAllowed -> "vpn"
                advancedAllowed -> "advanced"
                else -> "vpn"
            }
        )
    }

    var protocol by remember { mutableStateOf("socks5") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var auth by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var featureTab by remember { mutableStateOf("connection") }
    val profileStore = remember(context) { ProxyProfileStore(context.applicationContext) }
    val profileUpdates = remember { LatestRequest() }
    var profileMutationBusy by remember { mutableStateOf(false) }
    var savedProxies by remember { mutableStateOf(emptyList<SavedProxy>()) }
    var selectedSavedProxyId by remember { mutableStateOf<String?>(null) }
    var running by remember {
        mutableStateOf(ProxyLocalService.isRunning(context) || ProxyVpnService.isRunning(context))
    }
    var starting by remember { mutableStateOf(false) }
    var checkingEndpoint by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var highProtection by remember { mutableStateOf(RootWebRtcController.isEnabled(context)) }
    var rootAvailable by remember { mutableStateOf(false) }
    var rootBusy by remember { mutableStateOf(false) }
    var firewallPending by remember { mutableStateOf(RootWebRtcController.hasPendingRestore(context)) }
    var mockLocation by remember {
        mutableStateOf(
            context.getSharedPreferences("mock_location_options", Context.MODE_PRIVATE)
                .getBoolean("enabled", false)
        )
    }
    var locationMode by remember { mutableStateOf("auto") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var mockLocationAuthorized by remember { mutableStateOf<Boolean?>(null) }
    var mockLocationStatus by remember {
        mutableStateOf(
            if (mockLocation) tr("اضغط التحقق لاختيار التطبيق قبل الاتصال.", "Tap Verify to select the app before connecting.") else tr("غير مفعّل", "Disabled")
        )
    }
    var featureLoading by remember { mutableStateOf(false) }
    var featureStatus by remember { mutableStateOf<LocalMessage?>(null) }
    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }


    val coarseLocationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            mockLocationStatus = tr("تم منح إذن الموقع التقريبي اللازم لخدمات Google؛ جارٍ استكمال الاتصال…", "Approximate location permission for Google services was granted; continuing connection…")
            error = null
        } else {
            mockLocationStatus = tr("يلزم إذن الموقع التقريبي كي تستقبل خدمات Google إحداثيات الموقع الوهمي.", "Approximate location permission is required for Google services to receive mock location coordinates.")
            error = tr("لم يُمنح إذن الموقع التقريبي؛ لم يبدأ الاتصال ولم نقرأ موقعك الحقيقي.", "Approximate location permission was not granted; the connection was not started and your real location was not read.")
        }
    }

    // Best-effort request used by the plain VPN/local-proxy status notification.
    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(context, mode) {
        val prefs = context.getSharedPreferences(
            if (mode == "vpn") ProxyVpnService.PREFS else ProxyLocalService.PREFS,
            Context.MODE_PRIVATE,
        )
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            coroutineScope.launch {
                // Advanced mode is ready only after system-proxy verification.
                if (!starting && !stopping) {
                    running = if (mode == "vpn") ProxyVpnService.isRunning(context) else ProxyLocalService.isRunning(context)
                    if (!running) {
                        val failure = if (mode == "vpn") ProxyVpnService.lastError(context) else ProxyLocalService.lastError(context)
                        if (failure != null) error = failure
                    }
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(Unit) {
        // A killed process cannot run onDestroy. Keep the journal until cleanup succeeds.
        if (RootWebRtcController.hasPendingRestore(context) &&
            !withContext(Dispatchers.IO) { ProxyLocalService.isListenerReady(context) }) {
            val result = withContext(Dispatchers.IO) { RootWebRtcController.restore(context) }
            if (result.isFailure) error = tr("تحتاج حماية جلسة سابقة إلى استعادة: ${result.exceptionOrNull()?.message}", "Protection from a previous session needs to be restored: ${result.exceptionOrNull()?.message}")
        }
        while (true) {
            rootAvailable = withContext(Dispatchers.IO) { RootWebRtcController.isRootAvailable() }
            firewallPending = RootWebRtcController.hasPendingRestore(context)
            if (!featureLoading) {
                val featureListenerReady = withContext(Dispatchers.IO) {
                    FeatureProxyService.isListenerReady(context)
                }
                mockLocationAuthorized = locationController.isRunning() || featureListenerReady
            }
            delay(2000)
        }
    }

    fun toggleHighProtection() {
        if (rootBusy || running || starting || stopping || checkingEndpoint) return
        rootBusy = true
        error = null
        coroutineScope.launch {
            val enabling = !highProtection
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (enabling) RootWebRtcController.requestRoot().getOrThrow()
                    else RootWebRtcController.restore(context).getOrThrow()
                    RootWebRtcController.setEnabled(context, enabling)
                }
            }
            if (result.isSuccess) {
                highProtection = enabling
                if (enabling) rootAvailable = true
            } else {
                error = tr("تعذر تغيير الحماية العالية: ${result.exceptionOrNull()?.message}", "Could not change high protection: ${result.exceptionOrNull()?.message}")
            }
            rootBusy = false
        }
    }

    val mockLocationSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (mockLocation) {
            mockLocationStatus = tr("جارٍ التحقق من صلاحية الموقع الوهمي…", "Checking mock location permission…")
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    locationController.checkMockLocationAccess()
                }
                mockLocationAuthorized = result.isSuccess
                val cause = result.exceptionOrNull()
                mockLocationStatus = when {
                    result.isSuccess -> tr("تم اختيار التطبيق؛ صلاحية الموقع الوهمي جاهزة.", "App selected; mock location permission is ready.")
                    cause is SecurityException -> tr("لم يتم اختيار التطبيق بعد. اختر Kun cloak ثم ارجع إلى التطبيق.", "The app has not been selected yet. Select Kun cloak, then return to the app.")
                    else -> tr("تعذر التحقق من إعداد الموقع الوهمي؛ راجع سبب المشكلة أدناه.", "Could not verify mock location settings; see the problem details below.")
                }
                if (result.isFailure) {
                    error = ProxyFailureMessages.mockLocation(
                        if (cause is SecurityException) "mock location app not selected: ${cause.message.orEmpty()}"
                        else cause?.message
                    )
                    AdvancedOperationLog.exception(
                        context,
                        "فشل التحقق من اختيار Kun cloak كتطبيق موقع وهمي",
                        cause ?: IllegalStateException("App-op غير متاح"),
                    )
                }
            }
        }
    }

    fun openMockLocationSettings() {
        error = null
        runCatching {
            mockLocationSettingsLauncher.launch(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            )
        }.onFailure {
            error = ProxyFailureMessages.settingsPage(tr("خيارات المطوّر ثم اختيار تطبيق الموقع الوهمي", "Developer options, then Select mock location app"))
        }
    }

    fun selectProxyProfile(profile: SavedProxy) {
        if (running || starting || stopping || checkingEndpoint || profileMutationBusy) return
        profileUpdates.next()
        profileMutationBusy = true
        error = null
        ProxyVpnService.clearLastError(context)
        ProxyLocalService.clearLastError(context)
        selectedSavedProxyId = profile.id
        protocol = profile.protocol
        host = profile.host
        port = profile.port.toString()
        auth = profile.authenticationRequired
        username = profile.username
        password = profile.password
        coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { profileStore.select(profile.id); api.selectSavedProxy(profile.id) } }
                .onFailure { AdvancedOperationLog.exception(context, "تعذرت مزامنة اختيار البروكسي بالخادم؛ بقي الاختيار المحلي متاحًا للاتصال.", it) }
            profileMutationBusy = false
        }
    }

    fun saveProxyProfile(candidate: SavedProxy) {
        if (running || starting || stopping || checkingEndpoint || profileMutationBusy) return
        profileUpdates.next()
        profileMutationBusy = true
        coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val saved = api.saveSavedProxy(profileStore.save(candidate))
                    profileStore.save(saved)
                    profileStore.loadAll() to saved
                }
            }.onSuccess { (profiles, saved) ->
                savedProxies = profiles
                selectedSavedProxyId = saved.id
                protocol = saved.protocol
                host = saved.host
                port = saved.port.toString()
                auth = saved.authenticationRequired
                username = saved.username
                password = saved.password
                error = null
                AdvancedOperationLog.output(context, "حُفظ إعداد بروكسي محليًا في قاعدة البيانات المشفرة.")
            }.onFailure { error = ProxyFailureMessages.savedProxy(it.message, tr("حفظ البروكسي", "save proxy")) }
            profileMutationBusy = false
        }
    }

    fun deleteProxyProfile(profile: SavedProxy) {
        if (running || starting || stopping || checkingEndpoint || profileMutationBusy) return
        profileUpdates.next()
        profileMutationBusy = true
        coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    api.deleteSavedProxy(profile.id)
                    profileStore.delete(profile.id)
                    profileStore.loadAll()
                }
            }.onSuccess { profiles ->
                savedProxies = profiles
                val selectedProfile = profiles.firstOrNull { it.selected } ?: profiles.firstOrNull()
                selectedSavedProxyId = selectedProfile?.id
                if (selectedProfile != null) {
                    // Selection is already committed by delete(); do not send
                    // a redundant local write and network round trip here.
                    protocol = selectedProfile.protocol; host = selectedProfile.host
                    port = selectedProfile.port.toString(); auth = selectedProfile.authenticationRequired
                    username = selectedProfile.username; password = selectedProfile.password
                }
                else {
                    selectedSavedProxyId = null
                    host = ""; port = ""; username = ""; password = ""; auth = false
                }
            }.onFailure { error = ProxyFailureMessages.savedProxy(it.message, tr("حذف البروكسي المحفوظ", "delete saved proxy")) }
            profileMutationBusy = false
        }
    }

    suspend fun ensureFeatureProxy(): Int {
        check(selectedSavedProxyId != null && host.isNotBlank()) { tr("اختر بروكسيًا محفوظًا أولًا.", "Select a saved proxy first.") }
        val parsedPort = port.toIntOrNull()
        check(parsedPort in 1..65535) { tr("بيانات البروكسي المختار غير صالحة.", "The selected proxy details are invalid.") }
        if (FeatureProxyService.isRunning(context) && FeatureProxyService.isListenerReady(context)) {
            return FeatureProxyService.localPort(context)
        }
        if (FeatureProxyService.isRunning(context)) {
            AdvancedOperationLog.info(context, "اكتُشفت حالة قديمة لخدمة الميزات؛ جارٍ تنظيفها قبل إعادة التشغيل.")
            FeatureProxyService.stop(context)
            delay(350)
        }
        FeatureProxyService.start(context, protocol, host, parsedPort!!, if (auth) username else "", if (auth) password else "")
        repeat(80) {
            FeatureProxyService.lastError(context)?.let { throw IllegalStateException(it) }
            if (FeatureProxyService.isRunning(context) && FeatureProxyService.isListenerReady(context)) return FeatureProxyService.localPort(context)
            delay(250)
        }
        throw IllegalStateException(FeatureProxyService.lastError(context) ?: tr("تعذر تشغيل خدمة الميزات المستقلة.", "Could not start the independent features service."))
    }

    fun applyFeatureTimezone() {
        if (!wirelessReady) { featureStatus = LocalMessage("فعّل اتصال ADB أولًا من تبويب ADB.", "First enable ADB connection from the ADB tab."); return }
        featureLoading = true; featureStatus = LocalMessage("جارٍ تحديد المنطقة الزمنية عبر البروكسي…", "Detecting the time zone via the proxy…")
        coroutineScope.launch {
            runCatching {
                val port = withContext(Dispatchers.IO) { ensureFeatureProxy() }
                val timezone = withContext(Dispatchers.IO) { locationController.fetchProxyTimezone(port) }
                withContext(Dispatchers.IO) { AdvancedProxyTimezoneController.apply(context, timezone).getOrThrow() }
                featureStatus = LocalMessage("تم تطبيق المنطقة الزمنية: ${timezone.id}", "Successfully applied time zone: ${timezone.id}")
            }.onFailure { featureStatus = LocalMessage("تعذر تطبيق المنطقة الزمنية: ${it.message ?: "تحقق من ADB والبروكسي."}", "Could not apply the time zone: ${it.message ?: "Check ADB and the proxy."}") }
            featureLoading = false
        }
    }

    fun restoreFeatureTimezone() {
        if (!wirelessReady) { featureStatus = LocalMessage("فعّل اتصال ADB أولًا من تبويب ADB.", "First enable ADB connection from the ADB tab."); return }
        featureLoading = true
        coroutineScope.launch(Dispatchers.IO) {
            val result = AdvancedProxyTimezoneController.restore(context)
            withContext(Dispatchers.Main) {
                featureLoading = false
                featureStatus = result.fold({ LocalMessage("تمت استعادة المنطقة الزمنية الأصلية.", "Successfully restored the original time zone.") }, { LocalMessage("تعذرت الاستعادة: ${it.message}", "Could not restore: ${it.message}") })
            }
        }
    }

    fun startIndependentLocation() {
        if (locationMode == "manual" && (latitude.toDoubleOrNull() == null || longitude.toDoubleOrNull() == null)) { featureStatus = LocalMessage("أدخل خط العرض وخط الطول بشكل صحيح.", "Enter a valid latitude and longitude."); return }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            featureStatus = LocalMessage("يلزم إذن الموقع التقريبي لتشغيل الموقع الوهمي.", "Approximate location permission is required to start mock location.")
            coarseLocationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            return
        }
        featureLoading = true; featureStatus = LocalMessage("جارٍ تشغيل الموقع الوهمي…", "Starting mock location…")
        coroutineScope.launch {
            runCatching {
                locationController.checkMockLocationAccess().getOrThrow()
                val localPort = withContext(Dispatchers.IO) { ensureFeatureProxy() }
                val result = kotlinx.coroutines.suspendCancellableCoroutine<Result<Pair<Double, Double>>> { continuation ->
                    val callback: (Result<Pair<Double, Double>>) -> Unit = { if (continuation.isActive) continuation.resume(it) {} }
                    if (locationMode == "auto") locationController.startAutoThroughLocalProxy(localPort, callback)
                    else locationController.startManual(latitude.toDouble(), longitude.toDouble(), callback)
                }
                result.getOrThrow()
                mockLocationAuthorized = true
                featureStatus = LocalMessage("الموقع الوهمي يعمل كخدمة مستقلة عن تشغيل البروكسي.", "Mock location is running independently of the proxy.")
            }.onFailure { featureStatus = LocalMessage("تعذر تشغيل الموقع الوهمي: ${it.message ?: "تحقق من الصلاحيات."}", "Could not start mock location: ${it.message ?: "Check permissions."}") }
            featureLoading = false
        }
    }

    fun startMockLocationAndDisableDeveloperOptions() {
        if (selectedSavedProxyId == null) {
            featureStatus = LocalMessage("اختر بروكسيًا محفوظًا أولًا.", "Select a saved proxy first.")
            return
        }
        featureLoading = true
        featureStatus = LocalMessage("جارٍ إعداد الموقع الوهمي وإطفاء خيارات المطوّر عبر Wireless ADB…", "Preparing mock location and disabling Developer options via Wireless ADB…")
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                AdvancedMockDeveloperController.enableMockLocationAndDisableDeveloperOptions(context)
            }
            featureLoading = false
            result.onSuccess {
                featureStatus = LocalMessage(
                    "نُفذ الأمر. سيحاول التطبيق الآن مطابقة الموقع مع البروكسي المحدد؛ قد يؤدي إطفاء خيارات المطوّر إلى قطع ADB أو إيقاف الموقع الوهمي.",
                    "The command completed. The app will now try to match location to the selected proxy; disabling Developer options may disconnect ADB or stop mock location.",
                )
                startIndependentLocation()
            }.onFailure {
                featureStatus = LocalMessage("تعذر تنفيذ الأمر عبر Wireless ADB: ${it.message ?: "تحقق من اتصال ADB."}", "Could not run the command via Wireless ADB: ${it.message ?: "Check the ADB connection."}")
            }
        }
    }

    fun stopIndependentLocation() {
        locationController.stop()
        FeatureProxyService.stop(context)
        mockLocationAuthorized = false
        featureStatus = LocalMessage("تم إيقاف الموقع الوهمي.", "Successfully stopped mock location.")
    }

    LaunchedEffect(Unit) {
        // Render encrypted local profiles before waiting on the network.
        val ticket = profileUpdates.next()
        suspend fun showProfiles(profiles: List<SavedProxy>) {
            if (!profileUpdates.isCurrent(ticket)) return
            savedProxies = profiles
            // Reopening an already connected screen must still display its
            // saved profiles. Never replace an in-flight user's chosen profile.
            if ((running || starting || checkingEndpoint) && selectedSavedProxyId != null) return
            val selectedProfile = profiles.firstOrNull { it.selected } ?: profiles.firstOrNull()
            if (selectedProfile != null) {
                selectedSavedProxyId = selectedProfile.id
                protocol = selectedProfile.protocol; host = selectedProfile.host
                port = selectedProfile.port.toString(); auth = selectedProfile.authenticationRequired
                username = selectedProfile.username; password = selectedProfile.password
            }
        }
        runCatching { withContext(Dispatchers.IO) { profileStore.loadAll() } }
            .onSuccess { showProfiles(it) }
            .onFailure { AdvancedOperationLog.error(context, "تعذر قراءة البروكسيات المحلية المشفرة.") }
        runCatching {
            val remote = withContext(Dispatchers.IO) { api.savedProxies() }
            if (profileUpdates.isCurrent(ticket) && !profileMutationBusy && !running && !starting && !checkingEndpoint) {
                val merged = withContext(Dispatchers.IO) {
                    profileStore.mergeRemote(remote) { profileUpdates.isCurrent(ticket) }
                }
                showProfiles(merged)
            }
        }.onFailure {
            // A network error must not hide a working, saved local profile.
            if (savedProxies.isEmpty()) error = ProxyFailureMessages.savedProxy(it.message, tr("تحميل البروكسيات المحفوظة", "load saved proxies"))
            AdvancedOperationLog.error(context, "تعذرت مزامنة البروكسيات؛ بقيت البيانات المحلية متاحة.")
        }
    }

    LaunchedEffect(Unit) {
        if (!ProxyVpnService.isRunning(context) && !ProxyLocalService.isRunning(context)) {
            ProxyLocationController.recoverStaleFusedMockMode(context)
        }
        if (!ProxyLocalService.isRunning(context) &&
            (AdvancedSystemProxy.hasPendingRestore(context) ||
                AdvancedProxyTimezoneController.hasPendingRestore(context) ||
                AdvancedProxyLanguageController.hasPendingRestore(context))
        ) {
            AdvancedOperationLog.info(context, "اكتشاف جلسة متقدمة سابقة؛ محاولة استعادة اللغة والمنطقة الزمنية والبروكسي.")
            val languageRestore = withContext(Dispatchers.IO) {
                AdvancedProxyLanguageController.restore(context)
            }
            val timezoneRestore = withContext(Dispatchers.IO) {
                AdvancedProxyTimezoneController.restore(context)
            }
            val proxyRestore = withContext(Dispatchers.IO) {
                AdvancedSystemProxy.restore(
                    context,
                    "127.0.0.1:${ProxyLocalService.localPort(context)}"
                )
            }
            if (languageRestore.isFailure || timezoneRestore.isFailure || proxyRestore.isFailure) {
                AdvancedOperationLog.error(context, "تعذرت استعادة الجلسة السابقة تلقائيًا؛ يلزم اتصال ADB.")
                val failure = languageRestore.exceptionOrNull() ?: timezoneRestore.exceptionOrNull() ?: proxyRestore.exceptionOrNull()
                error = ProxyFailureMessages.advancedRestore(failure?.message)
            } else {
                AdvancedOperationLog.info(context, "اكتملت معالجة استعادة الجلسة السابقة.")
                mode = "vpn"
            }
        }
    }



    fun startLocation() {
        if (!mockLocation) {
            mockLocationStatus = tr("غير مفعّل", "Disabled")
            return
        }
        mockLocationStatus = tr("جارٍ تحديد الموقع وتفعيله…", "Determining and enabling the location…")
        val onStatus: (Result<Pair<Double, Double>>) -> Unit = { result ->
            coroutineScope.launch(Dispatchers.Main.immediate) {
                result.fold(
                    onSuccess = { coordinates ->
                        mockLocationAuthorized = true
                        mockLocationStatus = tr("موقع الخرائط الوهمي فعّال (Fused) — ${"%.4f".format(coordinates.first)}, ${"%.4f".format(coordinates.second)}.", "Mock map location is active (Fused) — ${"%.4f".format(coordinates.first)}, ${"%.4f".format(coordinates.second)}.")
                    },
                    onFailure = { failure ->
                        if (failure is SecurityException) mockLocationAuthorized = false
                        mockLocationStatus = if (failure is SecurityException) {
                            tr("Android لم يعتمد اختيار التطبيق؛ افتح خيارات المطوّر واختر Kun cloak.", "Android did not accept the app selection; open Developer options and select Kun cloak.")
                        } else {
                            tr("تعذر إرسال الإحداثيات؛ راجع سبب المشكلة وخطوات الإصلاح أدناه.", "Could not send coordinates; see the problem and repair steps below.")
                        }
                        AdvancedOperationLog.exception(context, "تعذر تشغيل/تحديث الموقع الوهمي", failure)
                        error = ProxyFailureMessages.mockLocation(
                            if (failure is SecurityException) "mock location app not selected: ${failure.message.orEmpty()}"
                            else "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
                        )
                    },
                )
            }
        }
        runCatching {
            if (locationMode == "auto") {
                val localPort = if (mode == "advanced") {
                    ProxyLocalService.localPort(context)
                } else {
                    ProxyVpnService.MOCK_LOCATION_PROXY_PORT
                }
                locationController.startAutoThroughLocalProxy(localPort, onStatus)
            } else {
                locationController.startManual(latitude.toDouble(), longitude.toDouble(), onStatus)
            }
        }.onFailure { onStatus(Result.failure(it)) }
    }

    // ── Advanced mode: local system proxy (shared ADB configured separately) ─
    fun launchAdvancedTunnel(allowUdp: Boolean) {
        error = null
        starting = true
        running = false
        AdvancedOperationLog.info(context, "========== بدء تشغيل البروكسي المتقدم ==========")
        AdvancedOperationLog.info(
            context,
            "الخيارات: protocol=${protocol.uppercase()}, port=${port.toIntOrNull() ?: "invalid"}, authentication=$auth؛ بيانات الاعتماد لا تُسجّل."
        )
        ProxyLocalService.clearLastError(context)
        runCatching {
            AdvancedOperationLog.info(context, "إرسال طلب تشغيل خدمة البروكسي المحلي إلى Android.")
            startLocalProxyService(context, protocol, host, port, username, password, highProtection, allowUdp && !highProtection)
        }.onFailure {
            AdvancedOperationLog.exception(context, "تعذر إرسال طلب تشغيل خدمة البروكسي", it)
            starting = false
            error = ProxyFailureMessages.fromThrowable(advanced = true, failure = it)
            return
        }

        // Keep the UI in "starting" until both the local inbound and Android's
        // system proxy have been verified. A service-running flag alone is not
        // enough to tell the user that device traffic is actually routed.
        coroutineScope.launch {
            val setupResult = withContext(Dispatchers.IO) {
                AdvancedOperationLog.info(context, "انتظار الخدمة والمنفذ المحلي، مع مهلة إضافية لصلاحية الروت عند تفعيل الحماية.")
                var ready = false
                for (attempt in 0 until (if (highProtection) 240 else 40)) {
                    if (ProxyLocalService.isRunning(context) && ProxyLocalService.isListenerReady(context)) {
                        ready = true
                        break
                    }
                    delay(250)
                }
                if (!ready || !ProxyLocalService.isRunning(context) || !ProxyLocalService.isListenerReady(context)) {
                    AdvancedOperationLog.error(context, "لم تصبح خدمة البروكسي والمنفذ المحلي جاهزين خلال المهلة.")
                    Result.failure(
                        IllegalStateException(
                            ProxyLocalService.lastError(context) ?: tr("لم تبدأ خدمة البروكسي المحلي.", "The local proxy service did not start.")
                        )
                    )
                } else {
                    val expectedProxy = "127.0.0.1:${ProxyLocalService.localPort(context)}"
                    AdvancedOperationLog.info(context, "أصبح المنفذ المحلي جاهزًا؛ بدء ضبط بروكسي نظام Android.")
                    val proxyResult = AdvancedSystemProxy.apply(context, expectedProxy)
                    if (proxyResult.isSuccess) api.resetNetworkConnections()
                    val result = if (proxyResult.isFailure) {
                        proxyResult
                    } else {
                        Result.success(Unit)
                    }
                    if (result.isSuccess &&
                        (!ProxyLocalService.isRunning(context) || !ProxyLocalService.isListenerReady(context))
                    ) {
                        AdvancedOperationLog.error(context, "توقفت الخدمة أو المنفذ أثناء تطبيق إعداد النظام.")
                        val proxyRestore = AdvancedSystemProxy.restore(context, expectedProxy)
                        val failure = proxyRestore.exceptionOrNull()
                        Result.failure(
                            IllegalStateException(
                                failure?.message ?: tr("توقفت خدمة البروكسي أثناء إعداد النظام.", "The proxy service stopped while configuring the system.")
                            )
                        )
                    } else {
                        result
                    }
                }
            }

            if (setupResult.isSuccess) {
                AdvancedOperationLog.output(context, "اكتمل تشغيل الوضع المتقدم بنجاح.")
                running = true
                starting = false
            } else {
                setupResult.exceptionOrNull()?.let {
                    AdvancedOperationLog.exception(context, "فشل تشغيل الوضع المتقدم", it)
                }
                val recovery = withContext(Dispatchers.IO) {
                    val proxyRestore = if (AdvancedSystemProxy.hasPendingRestore(context)) {
                        AdvancedSystemProxy.restore(context, "127.0.0.1:${ProxyLocalService.localPort(context)}")
                    } else Result.success(Unit)
                    val firewallRestore = RootWebRtcController.restore(context)
                    val expectedProxy = "127.0.0.1:${ProxyLocalService.localPort(context)}"
                    val serviceRunning = ProxyLocalService.isRunning(context)
                    val listenerReady = serviceRunning && ProxyLocalService.isListenerReady(context)
                    val systemProxyMatches = AdvancedSystemProxy.isApplied(context, expectedProxy)
                    val operational = AdvancedSystemProxy.isOperational(
                        serviceRunning = serviceRunning,
                        listenerReady = listenerReady,
                        systemProxyMatches = systemProxyMatches,
                        protectionRestored = firewallRestore.isSuccess,
                    )
                    Triple(
                        proxyRestore.isFailure || firewallRestore.isFailure,
                        operational,
                        proxyRestore.exceptionOrNull() ?: firewallRestore.exceptionOrNull(),
                    )
                }
                val (restoreFailed, proxyConfirmedActive, restoreFailure) = recovery
                if (proxyConfirmedActive) {
                    AdvancedOperationLog.output(context, "تأكدت الخدمة والمنفذ وإعداد بروكسي النظام بعد فشل خطوة غير أساسية؛ اعتُبر الاتصال نشطًا دون عرض خطأ اتصال كاذب.")
                    running = true
                    starting = false
                    error = null
                } else if (!restoreFailed) {
                    AdvancedOperationLog.info(context, "اكتملت معالجة الاستعادة؛ إيقاف الخدمة المحلية.")
                    ProxyLocalService.stop(context)
                    running = false
                } else {
                    // Keep the loopback listener alive if Android may still
                    // point at it; stopping it could strand all device traffic.
                    running = ProxyLocalService.isRunning(context)
                    starting = false
                    val cause = setupResult.exceptionOrNull()
                    error = ProxyFailureMessages.connection(
                        advanced = true,
                        details = cause?.message ?: restoreFailure?.message,
                    )
                    AdvancedOperationLog.error(context, "فشلت الاستعادة؛ أُبقيت الخدمة المحلية لتفادي قطع المرور.")
                    if (running) {
                        error += tr("\nتنبيه: تعذّر تأكيد إعداد بروكسي النظام أو استعادة الحماية، لذلك أبقينا الخدمة المحلية نشطة لتجنّب قطع المرور. أعد اتصال ADB وحاول الاستعادة مجددًا.", "\nWarning: the system proxy setting or protection restoration could not be verified, so the local service remains active to avoid interrupting traffic. Reconnect ADB and try restoring again.")
                    }
                }
            }
        }
    }

    fun requestStartAdvanced(allowUdp: Boolean) {
        val currentState = WirelessDebuggingManager.checkState(context)
        if (!wirelessReady || currentState != WirelessDebuggingManager.DebuggingState.READY) {
            AdvancedOperationLog.error(context, "رُفض بدء الوضع المتقدم: اتصال Wireless ADB غير جاهز.")
            error = ProxyFailureMessages.connection(
                advanced = true,
                details = "Wireless debugging is not paired or connected",
            )
            return
        }
        launchAdvancedTunnel(allowUdp)
    }
    fun stopAdvanced() {
        if (stopping) return
        stopping = true
        AdvancedOperationLog.info(context, "========== طلب إيقاف البروكسي المتقدم ==========")
        val expectedProxy = "127.0.0.1:${ProxyLocalService.localPort(context)}"
        coroutineScope.launch(Dispatchers.IO) {
            try {
                // Remove our device-wide firewall first so it cannot block ADB
                // reconnection or strand traffic if proxy restoration fails.
                val firewallRestore = RootWebRtcController.restore(context)
                val proxyRestore = AdvancedSystemProxy.restore(context, expectedProxy)
                val restoreResult = if (proxyRestore.isFailure) proxyRestore else firewallRestore
                if (restoreResult.isSuccess) {
                    // Closing pooled TLS sockets writes close_notify and must
                    // stay off Android's main thread to avoid NetworkOnMainThreadException.
                    runCatching { api.resetNetworkConnections() }
                }
                withContext(Dispatchers.Main) {
                    firewallPending = RootWebRtcController.hasPendingRestore(context)
                    if (restoreResult.isSuccess) {
                        AdvancedOperationLog.output(context, "استُعيد بروكسي Android؛ جارٍ إيقاف خدمة البروكسي المحلي.")
                        runCatching { ProxyLocalService.stop(context) }.onFailure {
                            AdvancedOperationLog.exception(context, "تعذر إرسال طلب إيقاف خدمة البروكسي المحلي", it)
                        }
                        running = false
                        error = null
                    } else {
                        AdvancedOperationLog.error(context, "تعذر إيقاف آمن: فشلت استعادة إعدادات البروكسي.")
                        error = ProxyFailureMessages.advancedRestore(restoreResult.exceptionOrNull()?.message)
                    }
                    stopping = false
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                AdvancedOperationLog.exception(context, "خطأ غير متوقع أثناء إيقاف البروكسي المتقدم", failure)
                withContext(Dispatchers.Main) {
                    firewallPending = RootWebRtcController.hasPendingRestore(context)
                    error = ProxyFailureMessages.advancedRestore(failure.message)
                    stopping = false
                }
            }
        }
    }

    // ── Recommended mode: one-tap VpnService tunnel ─────────────────────────
    fun launchVpnTunnel(allowUdp: Boolean) {
        error = null
        starting = true
        ProxyVpnService.clearLastError(context)
        ensureNotificationPermission()
        runCatching {
            ProxyVpnService.start(
                context,
                protocol,
                host,
                port,
                username,
                password,
                // Mock location owns a separate FeatureProxyService process.
                // VPN must never add or depend on the legacy shared inbound.
                includeMockLocationInbound = false,
                blockWebRtc = false,
                allowUdp = allowUdp,
            )
        }.onFailure {
            starting = false
            error = ProxyFailureMessages.fromThrowable(advanced = false, failure = it)
        }
    }

    var allowUdpForNextStart by remember { mutableStateOf(false) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) launchVpnTunnel(allowUdpForNextStart)
        else {
            starting = false
            error = ProxyFailureMessages.connection(false, "VPN permission was denied")
        }
    }

    fun requestStartVpn(allowUdp: Boolean) {
        allowUdpForNextStart = allowUdp
        // Don't flip `starting` yet: VpnService.prepare() may show an async,
        // user-driven system dialog first. `starting` (and its 1.5s polling
        // window below) only starts once launchVpnTunnel() actually runs.
        val consent = VpnService.prepare(context)
        if (consent != null) vpnPermissionLauncher.launch(consent) else launchVpnTunnel(allowUdp)
    }

    fun stopVpn() {
        error = null
        ProxyVpnService.clearLastError(context)
        ProxyVpnService.stop(context)
        running = false
    }

    fun requestStart() {
        if (running || starting || stopping || checkingEndpoint || profileMutationBusy) return
        val parsedPort = port.toIntOrNull()
        if (selectedSavedProxyId == null) {
            error = tr("أضف بروكسيًا واحفظه ثم اختره قبل بدء الاتصال.", "Add and save a proxy, then select it before connecting.")
            return
        }
        if (host.isBlank() || parsedPort !in 1..65535 || (auth && username.isBlank())) {
            error = tr("أدخل المضيف والمنفذ وبيانات المصادقة بشكل صحيح.", "Enter a valid host, port, and authentication details.")
            return
        }
        if (auth && password.isBlank()) {
            error = tr("أدخل كلمة مرور البروكسي أو أوقف خيار المصادقة.", "Enter the proxy password or disable authentication.")
            return
        }
        error = null
        ProxyVpnService.clearLastError(context)
        ProxyLocalService.clearLastError(context)
        if (protocol == "socks5") {
            checkingEndpoint = true
            coroutineScope.launch {
                val udpSupported = withContext(Dispatchers.IO) {
                    ProxyEndpointProbe.checkSocks5UdpAssociation(
                        host,
                        parsedPort!!,
                        if (auth) username else "",
                        if (auth) password else "",
                        timeoutMs = 1500,
                        trace = { stage -> AdvancedOperationLog.info(context, "فحص SOCKS5 UDP: $stage") },
                    ).isSuccess
                }
                if (udpSupported) AdvancedOperationLog.info(context, "يدعم البروكسي UDP؛ سيتم تمرير WebRTC عبره.")
                else AdvancedOperationLog.info(context, "لا يدعم البروكسي UDP أو لم يرد؛ سيتم تشغيل TCP فقط بدون رفض الاتصال.")
                checkingEndpoint = false
                if (mode == "vpn") requestStartVpn(udpSupported) else requestStartAdvanced(udpSupported)
            }
        } else {
            if (mode == "vpn") requestStartVpn(false) else requestStartAdvanced(false)
        }
    }

    fun stopProxy() {
        if (mode == "vpn") stopVpn() else stopAdvanced()
    }

    LaunchedEffect(starting, mode) {
        if (starting && mode == "vpn") {
            val deadline = android.os.SystemClock.elapsedRealtime() + 20_000L
            do {
                delay(100)
            } while (!ProxyVpnService.isRunning(context) &&
                ProxyVpnService.lastError(context) == null &&
                android.os.SystemClock.elapsedRealtime() < deadline)
            running = ProxyVpnService.isRunning(context)
            if (!running) {
                error = ProxyFailureMessages.connection(
                    advanced = false,
                    details = ProxyVpnService.lastError(context) ?: "VPN service failed to start",
                )
            }
            starting = false
        }
    }

    Box(Modifier.fillMaxSize().padding(padding)) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 142.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(KunPalette.SurfaceSoft).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = featureTab == "connection", onClick = { featureTab = "connection" }, label = { Text(tr("الاتصال", "Connection")) }, modifier = Modifier.weight(1f))
                FilterChip(selected = featureTab == "advanced", onClick = { featureTab = "advanced" }, label = { Text(tr("خيارات متقدمة", "Advanced options")) }, modifier = Modifier.weight(1f))
            }
        }
        if (featureTab == "connection") item {
            // ── Connection mode ────────────────────────────────────────────────────

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (mode == "advanced" && !wirelessReady) AdbRequiredPanel(
                    modifier = Modifier.fillMaxWidth(),
                    title = tr("البروكسي المتقدم", "Advanced proxy"),
                    description = tr("اتصل عبر صفحة ADB لبدء البروكسي. استعادة الحماية السابقة متاحة دون ADB.", "Connect via the ADB page to start the proxy. Previous protection can be restored without ADB."),
                    onGoToAdb = onGoToAdb,
                )
                Text(tr("طريقة الاتصال", "Connection method"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (vpnAllowed && advancedAllowed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        ModeOptionCard("VPN", tr("اتصال آمن", "Secure connection"), mode == "vpn", !running && !starting && !checkingEndpoint && !rootBusy && !firewallPending, Modifier.weight(1f)) { mode = "vpn"; error = null }
                        ModeOptionCard(tr("متقدم", "Advanced"), tr("بروكسي النظام عبر ADB", "System proxy via ADB"), mode == "advanced", !running && !starting && !checkingEndpoint && !rootBusy, Modifier.weight(1f)) { mode = "advanced"; error = null }
                    }
                } else if (vpnAllowed) {
                    ModeOptionCard("VPN", tr("اتصال آمن", "Secure connection"), true, !running && !starting && !checkingEndpoint, Modifier.fillMaxWidth()) { mode = "vpn"; error = null }
                } else {
                    ModeOptionCard(tr("متقدم", "Advanced"), tr("بروكسي النظام عبر ADB", "System proxy via ADB"), true, !running && !starting && !checkingEndpoint, Modifier.fillMaxWidth()) { mode = "advanced"; error = null }
                }
                ExpandableDetails(tr("معلومات الاتصال", "Connection information")) {
                    Text(
                        if (mode == "vpn") tr("اتصال VPN يبدأ بعد موافقة Android؛ لا يتطلب إعداد المطوّر.", "The VPN connection starts after Android approval; developer setup is not required.")
                        else tr("يتطلب الوضع المتقدم اتصال Wireless ADB، ويعمل مع التطبيقات التي تحترم بروكسي النظام.", "Advanced mode requires a Wireless ADB connection and works with apps that respect the system proxy."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (mode == "vpn") {
                    Text(
                        tr("يتم تكييف الاتصال تلقائيًا مع قدرات البروكسي؛ بروكسيات SOCKS5 التي لا تدعم UDP تعمل عبر TCP بشكل طبيعي.", "The connection automatically adapts to proxy capabilities; SOCKS5 proxies without UDP support work normally over TCP."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }

        if (featureTab == "connection" && mode == "advanced") item {
            KUNCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = ::toggleHighProtection,
                            enabled = (rootAvailable || highProtection) && !rootBusy && !running &&
                                !starting && !stopping && !checkingEndpoint,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 4.dp),
                        ) {
                            if (rootBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(if (highProtection) tr("حماية عالية — مفعّلة", "High protection — enabled") else tr("حماية عالية", "High protection"), Modifier.padding(horizontal = 8.dp))
                        }
                        Box(Modifier.align(Alignment.TopEnd).size(10.dp)
                            .background(if (rootAvailable) SuccessGreen else MaterialTheme.colorScheme.error, CircleShape))
                    }
                    Text(
                        if (rootAvailable) tr("الروت متاح — تُطلب الصلاحية عند التفعيل.", "Root is available — permission is requested when enabled.")
                        else tr("الروت غير مكتشف — متاحة للهواتف المروّتة فقط.", "Root not detected — available only on rooted phones."),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rootAvailable) SuccessGreen else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        tr("تعمل الحماية عند بدء البروكسي فقط، وتُزال عند إيقافه. تمنع UDP والاتصال المباشر عبر TCP خارج البروكسي على IPv4 وIPv6. قد تتوقف المكالمات والألعاب والتطبيقات التي تتجاهل بروكسي النظام.", "Protection runs only while the proxy is active and is removed when it stops. It blocks UDP and direct TCP connections outside the proxy on IPv4 and IPv6. Calls, games, and apps that ignore the system proxy may stop working."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        when {
                            firewallPending && running -> tr("الحماية الشبكية نشطة.", "Network protection is active.")
                            firewallPending -> tr("توجد قواعد حماية تحتاج إلى استعادة.", "Protection rules need to be restored.")
                            highProtection -> tr("جاهزة للاتصال التالي؛ لا توجد قواعد حماية نشطة الآن.", "Ready for the next connection; no protection rules are active now.")
                            else -> tr("الحماية غير مفعّلة.", "Protection is disabled.")
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (firewallPending && !running && !starting) OutlinedButton(
                        enabled = !rootBusy && !stopping,
                        onClick = {
                            rootBusy = true
                            coroutineScope.launch {
                                val result = withContext(Dispatchers.IO) { RootWebRtcController.restore(context) }
                                firewallPending = RootWebRtcController.hasPendingRestore(context)
                                error = result.exceptionOrNull()?.let { tr("تعذرت استعادة الشبكة: ${it.message}", "Could not restore the network: ${it.message}") }
                                rootBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("استعادة الشبكة وإزالة الحماية السابقة", "Restore network and remove previous protection")) }
                }
            }
        }

        // ── Saved proxy profiles ─────────────────────────────────────────────────
        if (featureTab == "connection") item {
            SavedProxyManagerCard(
                profiles = savedProxies,
                selectedId = selectedSavedProxyId,
                enabled = !running && !starting && !checkingEndpoint && !stopping && !profileMutationBusy,
                onSelect = { selectProxyProfile(it) },
                onSave = { saveProxyProfile(it) },
                onDelete = { deleteProxyProfile(it) },
            )
        }

        if (featureTab == "advanced") item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PageHeading(tr("إعدادات مستقلة", "Independent settings"), tr("خيارات متقدمة", "Advanced options"), tr("طبّق المنطقة الزمنية أو الموقع الوهمي أو حجم الشاشة كإعدادات مستقلة عن تشغيل البروكسي.", "Apply a time zone, mock location, or screen size independently of the proxy."))
                if (!wirelessReady) {
                    AdbRequiredPanel(
                        modifier = Modifier.fillMaxWidth(),
                        title = tr("اتصال ADB مطلوب", "ADB connection required"),
                        description = tr("فعّل Wireless ADB من تبويب ADB أولًا حتى يستطيع التطبيق تطبيق إعدادات النظام بأمان.", "First enable Wireless ADB from the ADB tab so the app can safely apply system settings."),
                        onGoToAdb = onGoToAdb,
                    )
                }
                AdvancedScreenSizeCard(
                    context = context,
                    wirelessReady = wirelessReady,
                    busyExternally = featureLoading,
                )
                KUNCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tr("المنطقة الزمنية", "Time zone"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(tr("يتم اكتشافها من البروكسي المحفوظ وتطبيقها مؤقتًا على الجهاز. لا تبدأ اتصال النظام.", "Detected from the saved proxy and temporarily applied to the device. This does not start the system connection."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KUNPrimaryButton(tr("تطبيق المنطقة", "Apply time zone"), onClick = ::applyFeatureTimezone, enabled = wirelessReady && !featureLoading, modifier = Modifier.weight(1f), loading = featureLoading && !AdvancedProxyTimezoneController.hasPendingRestore(context))
                            KUNSecondaryButton(tr("استعادة الأصلية", "Restore original"), onClick = ::restoreFeatureTimezone, enabled = wirelessReady && !featureLoading && AdvancedProxyTimezoneController.hasPendingRestore(context), modifier = Modifier.weight(1f))
                        }
                    }
                }
                KUNCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(tr("محاكاة الموقع", "Mock location"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(tr("اختر البروكسي المحفوظ ثم طبّق الموقع الوهمي. سيبقى مستقلًا عن زر تشغيل البروكسي.", "Select the saved proxy, then apply mock location. It remains independent of the proxy start button."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = locationMode == "auto", onClick = { locationMode = "auto" }, label = { Text(tr("موقع البروكسي تلقائيًا", "Automatic proxy location")) }, enabled = !featureLoading)
                            FilterChip(selected = locationMode == "manual", onClick = { locationMode = "manual" }, label = { Text(tr("إحداثيات يدوية", "Manual coordinates")) }, enabled = !featureLoading)
                        }
                        if (locationMode == "manual") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(latitude, { latitude = it }, Modifier.weight(1f), label = { Text(tr("خط العرض", "Latitude")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                            OutlinedTextField(longitude, { longitude = it }, Modifier.weight(1f), label = { Text(tr("خط الطول", "Longitude")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KUNPrimaryButton(tr("تطبيق الموقع", "Apply location"), onClick = ::startIndependentLocation, enabled = selectedSavedProxyId != null && !featureLoading, modifier = Modifier.weight(1f), loading = featureLoading)
                            KUNSecondaryButton(tr("إيقاف الموقع", "Stop location"), onClick = ::stopIndependentLocation, enabled = !featureLoading && (mockLocationAuthorized == true || locationController.isRunning() || FeatureProxyService.isRunning(context)), modifier = Modifier.weight(1f))
                        }
                        featureStatus?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = if (it.ar.startsWith("تم")) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(tr("قبل التطبيق: اختر البروكسي من تبويب الاتصال، ثم تأكد من اختيار Kun cloak كتطبيق موقع وهمي من خيارات المطوّر.", "Before applying: select a proxy on the Connection tab, then select Kun cloak as the mock location app in Developer options."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = ::openMockLocationSettings, modifier = Modifier.fillMaxWidth(), enabled = !featureLoading) { Text(tr("فتح إعداد تطبيق الموقع الوهمي", "Open mock location app settings")) }
                        OutlinedButton(
                            onClick = ::startMockLocationAndDisableDeveloperOptions,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = wirelessReady && selectedSavedProxyId != null && !featureLoading,
                        ) {
                            Text(tr("تشغيل الموقع الوهمي وإطفاء خيار المطوّر", "Start mock location & turn off Developer options"))
                        }
                        Text(
                            tr("ينفذ أوامر AppOps للتطبيق ثم يطفئ خيارات المطوّر. قد ينقطع Wireless ADB أو يتوقف الموقع الوهمي بعد ذلك.", "Sets this app's mock-location AppOps, then turns off Developer options. Wireless ADB may disconnect and mock location may stop afterward."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (mode == "advanced" && !running && !starting &&
            (AdvancedSystemProxy.hasPendingRestore(context) ||
                AdvancedProxyTimezoneController.hasPendingRestore(context) || firewallPending)
        ) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("جلسة سابقة تحتاج إلى استعادة الإعدادات.", "Settings from a previous session need to be restored."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = ::stopAdvanced,
                    enabled = !stopping,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (stopping) tr("جارٍ الاستعادة…", "Restoring…") else tr("استعادة إعدادات الجلسة السابقة", "Restore previous session settings")) }
            }
        }

    }

    val hasDetails = selectedSavedProxyId != null && host.isNotBlank() && port.isNotBlank()
    val canConnect = hasDetails && (mode == "vpn" || wirelessReady)
    if (featureTab == "connection") Surface(
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 12.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedVisibility(visible = error != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(13.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            error.orEmpty().lineSequence().firstOrNull().orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                        )
                        ExpandableDetails(tr("تفاصيل المشكلة", "Problem details")) {
                            Text(error.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Button(
                onClick = { if (running) stopProxy() else requestStart() },
                enabled = if (running) !stopping && !rootBusy else !starting && !checkingEndpoint && !stopping && !rootBusy && !profileMutationBusy && canConnect,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(17.dp),
                colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) {
                if (starting || checkingEndpoint || stopping) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(
                        when { running && mode == "vpn" -> tr("قطع اتصال VPN", "Disconnect VPN"); running -> tr("إيقاف البروكسي", "Stop proxy"); mode == "vpn" -> tr("اتصال", "Connect"); else -> tr("بدء بروكسي الجهاز", "Start device proxy") },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(if (running) SuccessGreen else if (starting || checkingEndpoint || stopping) KunPalette.Warning else KunPalette.Muted.copy(alpha = 0.55f), CircleShape))
                Text(
                    when { running -> tr("متصل", "Connected"); checkingEndpoint -> tr("جارٍ فحص إمكانية الوصول إلى الخادم…", "Checking server reachability…"); starting -> if (mode == "vpn") tr("بانتظار إذن Android…", "Waiting for Android permission…") else tr("جارٍ تشغيل البروكسي المحلي…", "Starting local proxy…"); stopping -> tr("جارٍ استعادة الاتصال المباشر…", "Restoring direct connection…"); else -> tr("غير متصل", "Disconnected") },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (running) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    }
}

@Composable private fun ModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(19.dp)
    Card(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else KunPalette.Border),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 2.dp else 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun startLocalProxyService(context: Context, protocol: String, host: String, port: String, username: String, password: String, blockWebRtc: Boolean, allowUdp: Boolean) {
    val intent = Intent(context, ProxyLocalService::class.java).apply {
        action = ProxyLocalService.ACTION_START
        putExtra(ProxyLocalService.EXTRA_PROTOCOL, protocol)
        putExtra(ProxyLocalService.EXTRA_HOST, host.trim())
        putExtra(ProxyLocalService.EXTRA_PORT, port.toInt())
        putExtra(ProxyLocalService.EXTRA_USERNAME, username)
        putExtra(ProxyLocalService.EXTRA_PASSWORD, password)
        putExtra(ProxyLocalService.EXTRA_BLOCK_WEBRTC, blockWebRtc)
        putExtra(ProxyLocalService.EXTRA_ALLOW_UDP, allowUdp)
        putExtra(ProxyLocalService.EXTRA_LOCAL_PORT, ProxyLocalService.DEFAULT_LOCAL_PORT)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
}
