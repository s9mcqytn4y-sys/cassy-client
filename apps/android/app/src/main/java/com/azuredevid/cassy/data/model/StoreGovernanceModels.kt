package com.azuredevid.cassy.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StorePaymentCredentialDto(
    @SerialName("id")
    val id: String? = null,
    @SerialName("store_id")
    val storeId: String? = null,
    @SerialName("environment")
    val environment: String = "sandbox",
    @SerialName("merchant_id")
    val merchantId: String = "",
    @SerialName("client_key")
    val clientKey: String = "",
    @SerialName("server_key_masked")
    val serverKeyMasked: String = "",
    @SerialName("is_enabled")
    val isEnabled: Boolean = true,
    @SerialName("fallback_static_qris_enabled")
    val fallbackStaticQrisEnabled: Boolean = true,
    @SerialName("validation_status")
    val validationStatus: String = "",
    @SerialName("connection_verified_at")
    val connectionVerifiedAt: String? = null,
    @SerialName("webhook_verified_at")
    val webhookVerifiedAt: String? = null,
    @SerialName("created_at")
    val createdAt: String? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null
)

@Serializable
data class PaymentCredentialInputDto(
    @SerialName("environment")
    val environment: String,
    @SerialName("merchant_id")
    val merchantId: String,
    @SerialName("client_key")
    val clientKey: String,
    @SerialName("server_key")
    val serverKey: String,
    @SerialName("is_enabled")
    val isEnabled: Boolean = true,
    @SerialName("fallback_static_qris_enabled")
    val fallbackStaticQrisEnabled: Boolean? = true,
    @SerialName("verify_live")
    val verifyLive: Boolean = false,
    @SerialName("signature_secret_key")
    val signatureSecretKey: String? = null
)

@Serializable
data class StoreCMSConfigDto(
    @SerialName("default_locale")
    val defaultLocale: String = "id-ID",
    @SerialName("supported_locales")
    val supportedLocales: List<String> = listOf("id-ID", "en-US"),
    @SerialName("hero_title_id")
    val heroTitleId: String = "Pesan & Bayar dari Meja",
    @SerialName("hero_title_en")
    val heroTitleEn: String = "Order & Pay at Table",
    @SerialName("hero_subtitle_id")
    val heroSubtitleId: String = "Pindai QR, pilih menu, lalu bayar dari meja",
    @SerialName("hero_subtitle_en")
    val heroSubtitleEn: String = "Scan the QR, pick from the menu, and pay at your table",
    @SerialName("hero_banner_url")
    val heroBannerUrl: String = "",
    @SerialName("announcement_banner_id")
    val announcementBannerId: String = "",
    @SerialName("announcement_banner_en")
    val announcementBannerEn: String = "",
    @SerialName("primary_hex")
    val primaryHex: String = "",
    @SerialName("accent_hex")
    val accentHex: String = "",
    @SerialName("high_contrast_mode")
    val highContrastMode: Boolean = false,
    @SerialName("hide_powered_by_badge")
    val hidePoweredByBadge: Boolean = false,
    @SerialName("custom_domain")
    val customDomain: String = "",
    @SerialName("public_contact_email")
    val publicContactEmail: String = "",
    @SerialName("operating_hours")
    val operatingHours: Map<String, DayOperatingHoursDto>? = null
)

@Serializable
data class DayOperatingHoursDto(
    @SerialName("open") val open: String = "08:00",
    @SerialName("close") val close: String = "22:00",
    @SerialName("closed") val closed: Boolean = false
)

@Serializable
data class StoreFeaturesResponseDto(
    @SerialName("features") val features: Map<String, Boolean> = emptyMap()
)

@Serializable
data class SetFeatureRequestDto(
    @SerialName("enabled") val enabled: Boolean
)

@Serializable
data class StoreCMSConfigInputDto(
    @SerialName("default_locale")
    val defaultLocale: String,
    @SerialName("supported_locales")
    val supportedLocales: List<String>,
    @SerialName("hero_title_id")
    val heroTitleId: String,
    @SerialName("hero_title_en")
    val heroTitleEn: String,
    @SerialName("hero_subtitle_id")
    val heroSubtitleId: String,
    @SerialName("hero_subtitle_en")
    val heroSubtitleEn: String,
    @SerialName("hero_banner_url")
    val heroBannerUrl: String,
    @SerialName("announcement_banner_id")
    val announcementBannerId: String? = null,
    @SerialName("announcement_banner_en")
    val announcementBannerEn: String? = null,
    @SerialName("primary_hex")
    val primaryHex: String,
    @SerialName("accent_hex")
    val accentHex: String,
    @SerialName("high_contrast_mode")
    val highContrastMode: Boolean = false,
    @SerialName("hide_powered_by_badge")
    val hidePoweredByBadge: Boolean = false,
    @SerialName("custom_domain")
    val customDomain: String = "",
    @SerialName("public_contact_email")
    val publicContactEmail: String = "",
    @SerialName("operating_hours")
    val operatingHours: Map<String, DayOperatingHoursDto>? = null
)

@Serializable
data class StoreSettingsDto(
    @SerialName("qr_service_mode")
    val qrServiceMode: String = "table",
    @SerialName("qr_ordering_paused")
    val qrOrderingPaused: Boolean = false,
    @SerialName("table_time_limit_minutes")
    val tableTimeLimitMinutes: Int = 90,
    @SerialName("table_timer_warning_minutes")
    val tableTimerWarningMinutes: Int = 15,
    @SerialName("static_qris_fallback_mode")
    val staticQrisFallbackMode: String = "auto",
    @SerialName("cashier_handles_bar")
    val cashierHandlesBar: Boolean = false,
    @SerialName("enabled_payment_methods")
    val enabledPaymentMethods: List<String> = emptyList(),
    @SerialName("outlet_daily_expense_limit")
    val outletDailyExpenseLimit: Long = 1000000L,
    @SerialName("default_opening_float")
    val defaultOpeningFloat: Long = 500000L
)

@Serializable
data class StoreSettingsPatchDto(
    @SerialName("qr_service_mode")
    val qrServiceMode: String? = null,
    @SerialName("qr_ordering_paused")
    val qrOrderingPaused: Boolean? = null,
    @SerialName("table_time_limit_minutes")
    val tableTimeLimitMinutes: Int? = null,
    @SerialName("table_timer_warning_minutes")
    val tableTimerWarningMinutes: Int? = null,
    @SerialName("static_qris_fallback_mode")
    val staticQrisFallbackMode: String? = null,
    @SerialName("cashier_handles_bar")
    val cashierHandlesBar: Boolean? = null,
    @SerialName("enabled_payment_methods")
    val enabledPaymentMethods: List<String>? = null
)


