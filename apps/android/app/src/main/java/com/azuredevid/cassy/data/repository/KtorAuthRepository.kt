package com.azuredevid.cassy.data.repository

import com.azuredevid.cassy.core.coroutines.runCatchingCancellable
import com.azuredevid.cassy.core.security.SessionManager
import com.azuredevid.cassy.data.network.HttpErrorMapper
import com.azuredevid.cassy.data.network.StaffIdentityDto
import com.azuredevid.cassy.domain.model.LocalPinVerifier
import com.azuredevid.cassy.domain.model.OfflinePinVerifier
import com.azuredevid.cassy.domain.model.StaffIdentity
import com.azuredevid.cassy.domain.repository.AuthLoginResult
import com.azuredevid.cassy.domain.repository.AuthRepository
import com.azuredevid.cassy.domain.repository.MobileBootstrapData
import com.azuredevid.cassy.domain.repository.PinSetupResult
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.auth.authProvider
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class StaffLoginRequestDto(
    @SerialName("store_slug") val storeSlug: String,
    val email: String = "",
    val badge: String = "",
    val pin: String,
    @SerialName("device_credential") val deviceCredential: String = ""
)

@Serializable
private data class OfflinePinVerifierDto(
    val verifier: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
) {
    fun toDomain(): OfflinePinVerifier = OfflinePinVerifier(verifier = verifier, updatedAt = updatedAt)
}

@Serializable
private data class StaffSessionResponseDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("access_token_expires_at") val accessTokenExpiresAt: String = "",
    @SerialName("session_expires_at") val sessionExpiresAt: String = "",
    val staff: StaffIdentityDto,
    val permissions: List<String> = emptyList(),
    @SerialName("pin_change_required") val pinChangeRequired: Boolean = false,
    @SerialName("offline_pin_verifier") val offlinePinVerifier: OfflinePinVerifierDto? = null
)

@Serializable
private data class StaffMeResponseDto(
    val staff: StaffIdentityDto,
    val permissions: List<String> = emptyList(),
    @SerialName("session_expires_at") val sessionExpiresAt: String = "",
    @SerialName("pin_change_required") val pinChangeRequired: Boolean = false
)

@Serializable
private data class ChangePinRequestDto(
    @SerialName("current_pin") val currentPin: String,
    @SerialName("new_pin") val newPin: String
)

@Serializable
private data class ForgotPinEmailRequestDto(
    @SerialName("store_slug") val storeSlug: String,
    val email: String
)

@Serializable
private data class ForgotPinSmsRequestDto(
    @SerialName("store_slug") val storeSlug: String,
    val phone: String
)

@Serializable
private data class ResetPinSmsRequestDto(
    @SerialName("store_slug") val storeSlug: String,
    val phone: String,
    val code: String,
    val pin: String
)

@Serializable
private data class SetupPinRequestDto(
    val token: String,
    val pin: String
)

@Serializable
private data class MessageResponseDto(
    val message: String = ""
)

@Serializable
private data class PinSetupResponseDto(
    val message: String = "",
    @SerialName("store_slug") val storeSlug: String = "",
    val email: String = ""
)

class KtorAuthRepository(
    private val httpClient: HttpClient,
    private val serverSettings: ServerSettingsRepository,
    private val sessionManager: SessionManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val realtimeClient: com.azuredevid.cassy.data.network.CassyRealtimeClient? = null,
    private val catalogCacheDao: com.azuredevid.cassy.data.local.CatalogCacheDao? = null
) : AuthRepository {

    override suspend fun login(
        storeSlug: String,
        email: String,
        badge: String,
        pin: String,
        deviceCredential: String?
    ): Result<AuthLoginResult> = withContext(ioDispatcher) {
        try {
            val previousStoreSlug = sessionManager.getStoreSlug()
            val baseUrl = serverSettings.getBaseUrl()
            val effectiveDeviceCred = deviceCredential?.trim().orEmpty()
                .ifBlank { sessionManager.getDeviceCredential().orEmpty() }

            val response = httpClient.post("$baseUrl/api/v1/auth/staff/login") {
                contentType(ContentType.Application.Json)
                setBody(
                    StaffLoginRequestDto(
                        storeSlug = storeSlug.trim().lowercase(),
                        email = email.trim(),
                        badge = badge.trim(),
                        pin = pin.trim(),
                        deviceCredential = effectiveDeviceCred
                    )
                )
            }

            if (!response.status.isSuccess()) {
                return@withContext Result.failure(
                    HttpErrorMapper.toDomainException(response, "Gagal masuk. Periksa kode toko, email, dan PIN.")
                )
            }

            val dto = response.body<StaffSessionResponseDto>()
            val staff = dto.staff.toDomain()
            val offlineVerifier = LocalPinVerifier.create(pin.trim())
            if (!previousStoreSlug.isNullOrBlank() &&
                !previousStoreSlug.equals(staff.storeSlug, ignoreCase = true)
            ) {
                runCatchingCancellable {
                    catalogCacheDao?.clearCategories(previousStoreSlug)
                    catalogCacheDao?.clearProducts(previousStoreSlug)
                }
                realtimeClient?.resetSequence()
            }

            // The bearer plugin caches the last token; without this a new staff member's calls go out
            // under the previous one's session until it expires.
            forgetCachedToken()
            sessionManager.saveLoginSession(
                accessToken = dto.accessToken,
                accessTokenExpiresAt = dto.accessTokenExpiresAt,
                sessionExpiresAt = dto.sessionExpiresAt,
                staff = staff,
                permissions = dto.permissions,
                pinChangeRequired = dto.pinChangeRequired,
                deviceCredential = effectiveDeviceCred.ifBlank { null },
                offlinePinVerifier = offlineVerifier
            )

            Result.success(
                AuthLoginResult(
                    staff = staff,
                    pinChangeRequired = dto.pinChangeRequired,
                    offlinePinVerifier = offlineVerifier
                )
            )
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal terhubung ke server autentikasi."))
        }
    }

    override suspend fun fetchMobileBootstrap(): Result<MobileBootstrapData> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl()
            val token = sessionManager.getAccessToken()
            val response = httpClient.get("$baseUrl/api/v1/mobile/bootstrap") {
                if (!token.isNullOrBlank()) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
            }

            if (!response.status.isSuccess()) {
                return@withContext Result.failure(
                    HttpErrorMapper.toDomainException(response, "Gagal memuat konfigurasi gerai dari server.")
                )
            }

            val bootstrap = response.body<MobileBootstrapData>()
            val existing = sessionManager.currentSession()
            if (existing?.staff != null && bootstrap.permissions.isNotEmpty()) {
                sessionManager.updateRefreshedTokens(
                    accessToken = existing.accessToken,
                    accessTokenExpiresAt = existing.accessTokenExpiresAt,
                    sessionExpiresAt = existing.sessionExpiresAt,
                    staff = existing.staff.copy(
                        storeId = bootstrap.storeId.ifBlank { existing.staff.storeId },
                        storeSlug = bootstrap.storeSlug.ifBlank { existing.staff.storeSlug },
                        storeName = bootstrap.storeName.ifBlank { existing.staff.storeName }
                    ),
                    permissions = bootstrap.permissions
                )
            }

            Result.success(bootstrap)
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal memuat konfigurasi gerai."))
        }
    }

    override suspend fun fetchMe(): Result<StaffIdentity> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl()
            val token = sessionManager.getAccessToken()
            val response = httpClient.get("$baseUrl/api/v1/auth/staff/me") {
                if (!token.isNullOrBlank()) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(
                    HttpErrorMapper.toDomainException(response, "Sesi staf tidak valid.")
                )
            }
            val dto = response.body<StaffMeResponseDto>()
            Result.success(dto.staff.toDomain())
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal memverifikasi sesi staf."))
        }
    }

    override suspend fun logout(): Result<Unit> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl()
            runCatchingCancellable {
                httpClient.post("$baseUrl/api/v1/auth/staff/logout") {
                    header("X-CSRF-Protection", "1")
                }
            }
            realtimeClient?.stop()
            runCatchingCancellable { catalogCacheDao?.clearAll() }
            sessionManager.clearSession(preserveDeviceBinding = true)
            forgetCachedToken()
            Result.success(Unit)
        } catch (t: Throwable) {
            realtimeClient?.stop()
            runCatchingCancellable { catalogCacheDao?.clearAll() }
            sessionManager.clearSession(preserveDeviceBinding = true)
            forgetCachedToken()
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal keluar dari sesi."))
        }
    }

    override suspend fun changePin(currentPin: String, newPin: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl().trimEnd('/')
            val response = httpClient.post("$baseUrl/api/v1/auth/staff/pin/change") {
                contentType(ContentType.Application.Json)
                setBody(ChangePinRequestDto(currentPin = currentPin.trim(), newPin = newPin.trim()))
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(HttpErrorMapper.toDomainException(response, "Gagal mengubah PIN staf."))
            }
            sessionManager.updateOfflinePinVerifier(
                verifier = LocalPinVerifier.create(newPin.trim()),
                pinChangeRequired = false
            )
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal mengubah PIN staf."))
        }
    }

    override suspend fun forgotPinByEmail(storeSlug: String, email: String): Result<String> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl().trimEnd('/')
            val response = httpClient.post("$baseUrl/api/v1/auth/staff/pin/forgot") {
                contentType(ContentType.Application.Json)
                setBody(ForgotPinEmailRequestDto(storeSlug = storeSlug.trim().lowercase(), email = email.trim()))
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(HttpErrorMapper.toDomainException(response, "Gagal mengirim tautan reset PIN."))
            }
            Result.success(response.body<MessageResponseDto>().message)
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal mengirim tautan reset PIN."))
        }
    }

    override suspend fun forgotPinBySms(storeSlug: String, phone: String): Result<String> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl().trimEnd('/')
            val response = httpClient.post("$baseUrl/api/v1/auth/staff/pin/forgot-sms") {
                contentType(ContentType.Application.Json)
                setBody(ForgotPinSmsRequestDto(storeSlug = storeSlug.trim().lowercase(), phone = phone.trim()))
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(HttpErrorMapper.toDomainException(response, "Gagal mengirim OTP reset PIN."))
            }
            Result.success(response.body<MessageResponseDto>().message)
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal mengirim OTP reset PIN."))
        }
    }

    override suspend fun resetPinWithSms(
        storeSlug: String,
        phone: String,
        code: String,
        newPin: String
    ): Result<PinSetupResult> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl().trimEnd('/')
            val response = httpClient.post("$baseUrl/api/v1/auth/staff/pin/reset-sms") {
                contentType(ContentType.Application.Json)
                setBody(
                    ResetPinSmsRequestDto(
                        storeSlug = storeSlug.trim().lowercase(),
                        phone = phone.trim(),
                        code = code.trim(),
                        pin = newPin.trim()
                    )
                )
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(HttpErrorMapper.toDomainException(response, "Gagal mereset PIN lewat SMS."))
            }
            val dto = response.body<PinSetupResponseDto>()
            Result.success(PinSetupResult(storeSlug = dto.storeSlug, email = dto.email, message = dto.message))
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal mereset PIN lewat SMS."))
        }
    }

    override suspend fun setupPinWithToken(token: String, newPin: String): Result<PinSetupResult> = withContext(ioDispatcher) {
        try {
            val baseUrl = serverSettings.getBaseUrl().trimEnd('/')
            val response = httpClient.post("$baseUrl/api/v1/auth/staff/pin/setup") {
                contentType(ContentType.Application.Json)
                setBody(SetupPinRequestDto(token = token.trim(), pin = newPin.trim()))
            }
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(HttpErrorMapper.toDomainException(response, "Gagal mengatur PIN baru."))
            }
            val dto = response.body<PinSetupResponseDto>()
            Result.success(PinSetupResult(storeSlug = dto.storeSlug, email = dto.email, message = dto.message))
        } catch (t: Throwable) {
            Result.failure(HttpErrorMapper.fromThrowable(t, "Gagal mengatur PIN baru."))
        }
    }

    private fun forgetCachedToken() {
        httpClient.authProvider<BearerAuthProvider>()?.clearToken()
    }
}
