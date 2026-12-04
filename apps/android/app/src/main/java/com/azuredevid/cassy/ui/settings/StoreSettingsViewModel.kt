package com.azuredevid.cassy.ui.settings

import com.azuredevid.cassy.ui.designsystem.toUiText
import com.azuredevid.cassy.ui.designsystem.UiText
import com.azuredevid.cassy.R
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.azuredevid.cassy.core.security.SessionManager
import com.azuredevid.cassy.data.repository.ServerSettingsRepository
import com.azuredevid.cassy.domain.model.DayOperatingHours
import com.azuredevid.cassy.domain.model.MidtransEnvironment
import com.azuredevid.cassy.domain.model.PaymentCredentialInput
import com.azuredevid.cassy.domain.model.QRServiceMode
import com.azuredevid.cassy.domain.model.StoreCMSConfigInput
import com.azuredevid.cassy.domain.model.StoreSettingsPatch
import com.azuredevid.cassy.domain.repository.StoreGovernanceRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class StoreSettingsUiState(
    val isLoading: Boolean = false,
    val selectedTabIndex: Int = 0,
    val hasManageAccess: Boolean = false,
    val hasOpsAccess: Boolean = false,
    val staffRoleLabel: String = "",

    // Midtrans BYOK Form
    val merchantId: String = "",
    val clientKey: String = "",
    val serverKey: String = "",
    val signatureSecretKey: String = "",
    val serverKeyMasked: String = "",
    val isServerKeyVisible: Boolean = false,
    val isMidtransEnabled: Boolean = true,
    val fallbackStaticQris: Boolean = true,
    val validationStatus: String = "",
    val connectionVerifiedAt: String? = null,
    val webhookVerifiedAt: String? = null,
    val isRefreshingMidtransEvidence: Boolean = false,
    val isVerifyingMidtrans: Boolean = false,
    val verificationStatus: String? = null,
    val verificationMessage: UiText? = null,
    val isSavingMidtrans: Boolean = false,

    // Brand CMS Form
    val heroTitleId: String = "Pesan & Bayar dari Meja",
    val heroTitleEn: String = "Order & Pay at Table",
    val heroSubtitleId: String = "Pindai QR, pilih menu, lalu bayar dari meja",
    val heroSubtitleEn: String = "Scan the QR, pick from the menu, and pay at your table",
    val heroBannerUrl: String = "",
    // Empty means no outlet colour: guests see the neutral ink fallback (PRD v4 Q9).
    val primaryHex: String = "",
    val accentHex: String = "",
    val hidePoweredByBadge: Boolean = false,
    val publicContactEmail: String = "",
    val operatingHours: Map<String, DayOperatingHours> = defaultOperatingHours(),
    val isSavingCms: Boolean = false,

    // Service Mode & Operational Policies (US4)
    val qrServiceMode: QRServiceMode = QRServiceMode.TABLE,
    val qrOrderingPaused: Boolean = false,
    val tableTimeLimitMinutes: Int = 90,
    val tableTimerWarningMinutes: Int = 15,
    val enabledPaymentMethods: List<String> = emptyList(),
    // Last list the server confirmed; null until settings load.
    val savedPaymentMethods: List<String>? = null,
    val audioCueMuted: Boolean = false,
    val isSavingSettings: Boolean = false,

    // Owner Governance Feature Flags (P-08)
    val featureFlags: Map<String, Boolean> = emptyMap(),
    val updatingFeatureKey: String? = null,


    val errorMessage: UiText? = null,
    val successMessage: UiText? = null
) {
    val isSandbox: Boolean
        get() = serverKey.startsWith("SB-") || clientKey.startsWith("SB-") || serverKeyMasked.startsWith("SB-")

    val isMerchantIdValid: Boolean get() = merchantId.trim().length >= 4

    val isClientKeyValid: Boolean
        get() {
            val key = clientKey.trim()
            if (key.length < 16) return false
            return if (isSandbox) key.startsWith("SB-Mid-client-") else key.startsWith("Mid-client-")
        }

    val isServerKeyValid: Boolean
        get() {
            val key = serverKey.trim()
            if (key.length !in 16..128) return false
            return if (isSandbox) key.startsWith("SB-Mid-server-") else key.startsWith("Mid-server-")
        }

    val hasStoredServerKey: Boolean
        get() = serverKeyMasked.isNotBlank()

    /**
     * Allows partial BYOK updates (toggle Midtrans active state, Static QRIS fallback, or Client Key)
     * without re-typing the raw Server Key when an encrypted key is already stored on the server.
     */
    val canSubmitMidtransForm: Boolean
        get() = isMerchantIdValid &&
            isClientKeyValid &&
            (isServerKeyValid || (serverKey.isBlank() && hasStoredServerKey)) &&
            signatureSecretKey.trim().length <= 512

    val isHeroBannerUrlValid: Boolean
        get() {
            val clean = heroBannerUrl.trim()
            return clean.isEmpty() || clean.startsWith("https://", ignoreCase = true)
        }

    val isPrimaryHexValid: Boolean get() = isOptionalHexValid(primaryHex)
    val isAccentHexValid: Boolean get() = isOptionalHexValid(accentHex)

    companion object {
        private val HEX_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")

        fun isOptionalHexValid(value: String): Boolean {
            val clean = value.trim()
            return clean.isEmpty() || HEX_PATTERN.matches(clean)
        }

        val OPERATING_DAY_KEYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

        fun defaultOperatingHours(): Map<String, DayOperatingHours> =
            OPERATING_DAY_KEYS.associateWith { DayOperatingHours() }
    }
}

sealed interface StoreSettingsUiEffect {
    data class ShowSnackbar(val message: UiText, val isError: Boolean = false) : StoreSettingsUiEffect
}

sealed interface StoreSettingsUiEvent {
    data class SelectTab(val tabIndex: Int) : StoreSettingsUiEvent

    // Midtrans Events
    data class UpdateMerchantId(val value: String) : StoreSettingsUiEvent
    data class UpdateClientKey(val value: String) : StoreSettingsUiEvent
    data class UpdateServerKey(val value: String) : StoreSettingsUiEvent
    data class UpdateSignatureSecretKey(val value: String) : StoreSettingsUiEvent
    data object ToggleServerKeyVisibility : StoreSettingsUiEvent
    data class ToggleMidtransEnabled(val enabled: Boolean) : StoreSettingsUiEvent
    data class ToggleFallbackStaticQris(val enabled: Boolean) : StoreSettingsUiEvent
    data object VerifyAndSaveMidtrans : StoreSettingsUiEvent
    data object SaveMidtransCredentials : StoreSettingsUiEvent
    data object RefreshMidtransEvidence : StoreSettingsUiEvent

    // CMS Events
    data class UpdateHeroTitleId(val value: String) : StoreSettingsUiEvent
    data class UpdateHeroTitleEn(val value: String) : StoreSettingsUiEvent
    data class UpdateHeroSubtitleId(val value: String) : StoreSettingsUiEvent
    data class UpdateHeroSubtitleEn(val value: String) : StoreSettingsUiEvent
    data class UpdateHeroBannerUrl(val value: String) : StoreSettingsUiEvent
    data class UpdatePrimaryHex(val value: String) : StoreSettingsUiEvent
    data class UpdateAccentHex(val value: String) : StoreSettingsUiEvent
    data class ToggleWhiteLabel(val hideBadge: Boolean) : StoreSettingsUiEvent
    data class UpdatePublicContactEmail(val value: String) : StoreSettingsUiEvent
    data class UpdateOperatingDay(val dayKey: String, val hours: DayOperatingHours) : StoreSettingsUiEvent
    data object SaveStoreCms : StoreSettingsUiEvent

    // Service Mode & Operational Events (US4)
    data class SetServiceMode(val mode: QRServiceMode) : StoreSettingsUiEvent
    data class ToggleEmergencyQrPause(val paused: Boolean) : StoreSettingsUiEvent
    data class UpdateTableTimeLimit(val minutes: Int) : StoreSettingsUiEvent
    data class ToggleRemotePaymentMethod(val method: String, val enabled: Boolean) : StoreSettingsUiEvent
    data class ToggleAudioCueMuted(val muted: Boolean) : StoreSettingsUiEvent
    data object SaveStoreSettings : StoreSettingsUiEvent

    // Feature Flags Events (P-08)
    data class ToggleFeatureFlag(val key: String, val enabled: Boolean) : StoreSettingsUiEvent


    data object DismissMessage : StoreSettingsUiEvent
}

class StoreSettingsViewModel(
    private val repository: StoreGovernanceRepository,
    private val sessionManager: SessionManager,
    private val serverSettings: ServerSettingsRepository? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        StoreSettingsUiState(
            selectedTabIndex = (savedStateHandle.get<Int>(KEY_SELECTED_TAB) ?: 0).coerceIn(0, 5),
            audioCueMuted = serverSettings?.isAudioCueMuted() ?: false
        )
    )
    val uiState: StateFlow<StoreSettingsUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<StoreSettingsUiEffect>()
    val effects: SharedFlow<StoreSettingsUiEffect> = _effects.asSharedFlow()

    init {
        loadAllData()
    }

    private fun loadAllData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val session = sessionManager.awaitLoaded() ?: sessionManager.currentSession()
            val role = session?.staff?.role.orEmpty()
            val canManage = session != null && (
                role.equals("owner", ignoreCase = true) ||
                    session.permissions.any { it == "store.settings.manage" }
                )
            val canOps = canManage || (session != null && (
                role.equals("manager", ignoreCase = true) ||
                    session.permissions.any { it == "store.ops.manage" }
                ))

            _uiState.update { current ->
                current.copy(
                    hasManageAccess = canManage,
                    hasOpsAccess = canOps,
                    staffRoleLabel = role
                )
            }

            if (!canManage) {
                if (session != null) {
                    repository.getStoreSettings().onSuccess { settings ->
                        _uiState.update { current ->
                            current.copy(
                                qrServiceMode = settings.qrServiceMode,
                                qrOrderingPaused = settings.qrOrderingPaused,
                                tableTimeLimitMinutes = settings.tableTimeLimitMinutes,
                                tableTimerWarningMinutes = settings.tableTimerWarningMinutes,
                                enabledPaymentMethods = settings.enabledPaymentMethods,
                                savedPaymentMethods = settings.enabledPaymentMethods
                            )
                        }
                    }
                }
                _uiState.update { it.copy(isLoading = false) }
                return@launch
            }

            repository.getPaymentCredentials().onSuccess { creds ->
                _uiState.update { current ->
                    current.copy(
                        merchantId = creds.merchantId,
                        clientKey = creds.clientKey,
                        serverKeyMasked = creds.serverKeyMasked,
                        isMidtransEnabled = creds.isEnabled,
                        fallbackStaticQris = creds.fallbackStaticQrisEnabled,
                        validationStatus = creds.validationStatus,
                        connectionVerifiedAt = creds.connectionVerifiedAt,
                        webhookVerifiedAt = creds.webhookVerifiedAt
                    )
                }
            }

            repository.getStoreCMS().onSuccess { cms ->
                _uiState.update { current ->
                    current.copy(
                        heroTitleId = cms.heroTitleId,
                        heroTitleEn = cms.heroTitleEn,
                        heroSubtitleId = cms.heroSubtitleId,
                        heroSubtitleEn = cms.heroSubtitleEn,
                        heroBannerUrl = cms.heroBannerUrl,
                        primaryHex = cms.primaryHex,
                        accentHex = cms.accentHex,
                        hidePoweredByBadge = cms.hidePoweredByBadge,
                        publicContactEmail = cms.publicContactEmail,
                        operatingHours = if (cms.operatingHours.isNotEmpty()) {
                            StoreSettingsUiState.defaultOperatingHours() + cms.operatingHours
                        } else {
                            StoreSettingsUiState.defaultOperatingHours()
                        }
                    )
                }
            }

            repository.getStoreFeatures().onSuccess { flags ->
                _uiState.update { current -> current.copy(featureFlags = flags) }
            }

            repository.getStoreSettings().onSuccess { settings ->
                _uiState.update { current ->
                    current.copy(
                        qrServiceMode = settings.qrServiceMode,
                        qrOrderingPaused = settings.qrOrderingPaused,
                        tableTimeLimitMinutes = settings.tableTimeLimitMinutes,
                        tableTimerWarningMinutes = settings.tableTimerWarningMinutes,
                        enabledPaymentMethods = settings.enabledPaymentMethods,
                        savedPaymentMethods = settings.enabledPaymentMethods
                    )
                }
            }

            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun onEvent(event: StoreSettingsUiEvent) {
        when (event) {
            is StoreSettingsUiEvent.SelectTab -> {
                val bounded = event.tabIndex.coerceIn(0, 5)
                savedStateHandle[KEY_SELECTED_TAB] = bounded
                _uiState.update { it.copy(selectedTabIndex = bounded) }
            }

            is StoreSettingsUiEvent.UpdateMerchantId -> _uiState.update { it.copy(merchantId = event.value) }
            is StoreSettingsUiEvent.UpdateClientKey -> _uiState.update { it.copy(clientKey = event.value) }
            is StoreSettingsUiEvent.UpdateServerKey -> _uiState.update { it.copy(serverKey = event.value) }
            is StoreSettingsUiEvent.UpdateSignatureSecretKey -> _uiState.update { it.copy(signatureSecretKey = event.value) }
            StoreSettingsUiEvent.ToggleServerKeyVisibility -> {
                _uiState.update { it.copy(isServerKeyVisible = !it.isServerKeyVisible) }
            }
            is StoreSettingsUiEvent.ToggleMidtransEnabled -> _uiState.update { it.copy(isMidtransEnabled = event.enabled) }
            is StoreSettingsUiEvent.ToggleFallbackStaticQris -> _uiState.update { it.copy(fallbackStaticQris = event.enabled) }
            StoreSettingsUiEvent.VerifyAndSaveMidtrans -> persistMidtransCredentials(verifyLive = true)
            StoreSettingsUiEvent.SaveMidtransCredentials -> persistMidtransCredentials(verifyLive = false)
            StoreSettingsUiEvent.RefreshMidtransEvidence -> refreshMidtransEvidence()

            is StoreSettingsUiEvent.UpdateHeroTitleId -> _uiState.update { it.copy(heroTitleId = event.value) }
            is StoreSettingsUiEvent.UpdateHeroTitleEn -> _uiState.update { it.copy(heroTitleEn = event.value) }
            is StoreSettingsUiEvent.UpdateHeroSubtitleId -> _uiState.update { it.copy(heroSubtitleId = event.value) }
            is StoreSettingsUiEvent.UpdateHeroSubtitleEn -> _uiState.update { it.copy(heroSubtitleEn = event.value) }
            is StoreSettingsUiEvent.UpdateHeroBannerUrl -> _uiState.update { it.copy(heroBannerUrl = event.value) }
            is StoreSettingsUiEvent.UpdatePrimaryHex -> _uiState.update { it.copy(primaryHex = event.value) }
            is StoreSettingsUiEvent.UpdateAccentHex -> _uiState.update { it.copy(accentHex = event.value) }
            is StoreSettingsUiEvent.ToggleWhiteLabel -> _uiState.update { it.copy(hidePoweredByBadge = event.hideBadge) }
            is StoreSettingsUiEvent.UpdatePublicContactEmail -> _uiState.update { it.copy(publicContactEmail = event.value) }
            is StoreSettingsUiEvent.UpdateOperatingDay -> _uiState.update { current ->
                current.copy(operatingHours = current.operatingHours + (event.dayKey to event.hours))
            }
            StoreSettingsUiEvent.SaveStoreCms -> saveCms()

            is StoreSettingsUiEvent.SetServiceMode -> _uiState.update { it.copy(qrServiceMode = event.mode) }
            is StoreSettingsUiEvent.ToggleEmergencyQrPause -> _uiState.update { it.copy(qrOrderingPaused = event.paused) }
            is StoreSettingsUiEvent.UpdateTableTimeLimit -> _uiState.update { it.copy(tableTimeLimitMinutes = event.minutes) }
            is StoreSettingsUiEvent.ToggleAudioCueMuted -> {
                serverSettings?.setAudioCueMuted(event.muted)
                _uiState.update { it.copy(audioCueMuted = event.muted) }
            }
            is StoreSettingsUiEvent.ToggleFeatureFlag -> toggleFeatureFlag(event.key, event.enabled)
            is StoreSettingsUiEvent.ToggleRemotePaymentMethod -> {
                _uiState.update { current ->
                    if (!current.validationStatus.equals("valid", ignoreCase = true) && event.enabled) {
                        return@update current.copy(errorMessage = UiText.res(R.string.settings_msg_byok_required))
                    }
                    val updated = if (event.enabled) {
                        (current.enabledPaymentMethods + event.method).distinct()
                    } else {
                        current.enabledPaymentMethods.filterNot { it == event.method }
                    }
                    current.copy(enabledPaymentMethods = updated, errorMessage = null)
                }
            }
            StoreSettingsUiEvent.SaveStoreSettings -> saveSettings()


            StoreSettingsUiEvent.DismissMessage -> {
                _uiState.update { it.copy(errorMessage = null, successMessage = null) }
            }
        }
    }

    private fun refreshMidtransEvidence() {
        val state = _uiState.value
        if (!state.hasManageAccess || state.isRefreshingMidtransEvidence || state.isVerifyingMidtrans || state.isSavingMidtrans) return
        _uiState.update { it.copy(isRefreshingMidtransEvidence = true) }
        viewModelScope.launch {
            repository.getPaymentCredentials().onSuccess { creds ->
                _uiState.update {
                    it.copy(
                        serverKeyMasked = creds.serverKeyMasked,
                        connectionVerifiedAt = creds.connectionVerifiedAt,
                        webhookVerifiedAt = creds.webhookVerifiedAt
                    )
                }
            }.onFailure { error ->
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(error.toUiText(R.string.midtrans_refresh_error), isError = true))
            }
            _uiState.update { it.copy(isRefreshingMidtransEvidence = false) }
        }
    }

    private fun persistMidtransCredentials(verifyLive: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            if (!state.hasManageAccess) {
                val denied = UiText.res(R.string.settings_msg_access_denied)
                _uiState.update { it.copy(errorMessage = denied) }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(denied, isError = true))
                return@launch
            }

            if (!state.canSubmitMidtransForm) {
                val msg = UiText.res(R.string.settings_msg_midtrans_incomplete)
                _uiState.update {
                    it.copy(
                        verificationStatus = if (verifyLive) "error" else it.verificationStatus,
                        verificationMessage = if (verifyLive) msg else it.verificationMessage,
                        errorMessage = msg
                    )
                }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                return@launch
            }

            _uiState.update {
                it.copy(
                    isSavingMidtrans = !verifyLive,
                    isVerifyingMidtrans = verifyLive,
                    verificationStatus = if (verifyLive) "testing" else it.verificationStatus,
                    verificationMessage = if (verifyLive) UiText.res(R.string.settings_msg_midtrans_contacting) else it.verificationMessage,
                    errorMessage = null
                )
            }

            val env = if (state.isSandbox) MidtransEnvironment.SANDBOX else MidtransEnvironment.PRODUCTION
            val input = PaymentCredentialInput(
                environment = env,
                merchantId = state.merchantId.trim(),
                clientKey = state.clientKey.trim(),
                serverKey = state.serverKey.trim(),
                isEnabled = state.isMidtransEnabled,
                fallbackStaticQrisEnabled = state.fallbackStaticQris,
                verifyLive = verifyLive,
                signatureSecretKey = state.signatureSecretKey.trim().ifEmpty { null }
            )

            repository.savePaymentCredentials(input)
                .onSuccess { creds ->
                    val successText = if (verifyLive) {
                        UiText.res(R.string.midtrans_connection_confirmed)
                    } else {
                        UiText.res(R.string.settings_msg_midtrans_saved)
                    }
                    _uiState.update {
                        it.copy(
                            isSavingMidtrans = false,
                            isVerifyingMidtrans = false,
                            serverKeyMasked = creds.serverKeyMasked,
                            serverKey = "",
                            signatureSecretKey = "",
                            validationStatus = creds.validationStatus,
                            connectionVerifiedAt = creds.connectionVerifiedAt,
                            webhookVerifiedAt = creds.webhookVerifiedAt,
                            verificationStatus = if (verifyLive) "success" else it.verificationStatus,
                            verificationMessage = if (verifyLive) successText else it.verificationMessage,
                            successMessage = successText
                        )
                    }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(successText))
                }
                .onFailure { error ->
                    val msg = error.toUiText(R.string.settings_msg_midtrans_save_failed)
                    _uiState.update {
                        it.copy(
                            isSavingMidtrans = false,
                            isVerifyingMidtrans = false,
                            verificationStatus = if (verifyLive) "error" else it.verificationStatus,
                            verificationMessage = if (verifyLive) msg else it.verificationMessage,
                            errorMessage = msg
                        )
                    }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                }
        }
    }

    private fun saveCms() {
        viewModelScope.launch {
            val state = _uiState.value
            if (!state.hasManageAccess) {
                val denied = UiText.res(R.string.settings_msg_access_denied)
                _uiState.update { it.copy(errorMessage = denied) }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(denied, isError = true))
                return@launch
            }
            if (!state.isHeroBannerUrlValid || !state.isPrimaryHexValid || !state.isAccentHexValid) {
                val msg = UiText.res(R.string.settings_msg_cms_invalid)
                _uiState.update { it.copy(errorMessage = msg) }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                return@launch
            }

            _uiState.update { it.copy(isSavingCms = true, errorMessage = null) }

            val input = StoreCMSConfigInput(
                heroTitleId = state.heroTitleId.trim(),
                heroTitleEn = state.heroTitleEn.trim(),
                heroSubtitleId = state.heroSubtitleId.trim(),
                heroSubtitleEn = state.heroSubtitleEn.trim(),
                heroBannerUrl = state.heroBannerUrl.trim(),
                primaryHex = state.primaryHex.trim(),
                accentHex = state.accentHex.trim(),
                hidePoweredByBadge = state.hidePoweredByBadge,
                publicContactEmail = state.publicContactEmail.trim(),
                operatingHours = state.operatingHours
            )

            repository.saveStoreCMS(input)
                .onSuccess {
                    val msg = UiText.res(R.string.settings_msg_cms_saved)
                    _uiState.update { it.copy(isSavingCms = false, successMessage = msg) }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg))
                }
                .onFailure { error ->
                    val msg = error.toUiText(R.string.settings_msg_cms_save_failed)
                    _uiState.update { it.copy(isSavingCms = false, errorMessage = msg) }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                }
        }
    }

    private fun saveSettings() {
        viewModelScope.launch {
            val state = _uiState.value
            if (!state.hasOpsAccess && !state.hasManageAccess) {
                val denied = UiText.res(R.string.settings_msg_access_denied)
                _uiState.update { it.copy(errorMessage = denied) }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(denied, isError = true))
                return@launch
            }

            _uiState.update { it.copy(isSavingSettings = true, errorMessage = null) }

            val patch = StoreSettingsPatch(
                qrServiceMode = state.qrServiceMode,
                qrOrderingPaused = state.qrOrderingPaused,
                tableTimeLimitMinutes = state.tableTimeLimitMinutes,
                tableTimerWarningMinutes = state.tableTimerWarningMinutes,
                // Remote payment channels stay owner-only.
                enabledPaymentMethods = state.enabledPaymentMethods.takeIf {
                    state.hasManageAccess && state.savedPaymentMethods != null && it != state.savedPaymentMethods
                }
            )

            repository.updateStoreSettings(patch)
                .onSuccess { settings ->
                    val msg = UiText.res(R.string.settings_msg_policy_saved)
                    _uiState.update {
                        it.copy(
                            isSavingSettings = false,
                            qrServiceMode = settings.qrServiceMode,
                            qrOrderingPaused = settings.qrOrderingPaused,
                            enabledPaymentMethods = settings.enabledPaymentMethods,
                            savedPaymentMethods = settings.enabledPaymentMethods,
                            successMessage = msg
                        )
                    }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg))
                }
                .onFailure { error ->
                    val msg = error.toUiText(R.string.settings_msg_policy_save_failed)
                    _uiState.update { it.copy(isSavingSettings = false, errorMessage = msg) }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                }
        }
    }

    private fun toggleFeatureFlag(key: String, enabled: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            if (!state.hasManageAccess) {
                val denied = UiText.res(R.string.settings_msg_access_denied)
                _uiState.update { it.copy(errorMessage = denied) }
                _effects.emit(StoreSettingsUiEffect.ShowSnackbar(denied, isError = true))
                return@launch
            }
            _uiState.update { it.copy(updatingFeatureKey = key, errorMessage = null) }
            repository.setStoreFeature(key, enabled)
                .onSuccess { updated ->
                    val msg = UiText.res(R.string.settings_msg_feature_saved)
                    _uiState.update {
                        it.copy(
                            updatingFeatureKey = null,
                            featureFlags = updated,
                            successMessage = msg
                        )
                    }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg))
                }
                .onFailure { error ->
                    val msg = error.toUiText(R.string.settings_msg_feature_save_failed)
                    _uiState.update { it.copy(updatingFeatureKey = null, errorMessage = msg) }
                    _effects.emit(StoreSettingsUiEffect.ShowSnackbar(msg, isError = true))
                }
        }
    }

    private companion object {
        const val KEY_SELECTED_TAB = "store_settings_selected_tab"
    }
}
