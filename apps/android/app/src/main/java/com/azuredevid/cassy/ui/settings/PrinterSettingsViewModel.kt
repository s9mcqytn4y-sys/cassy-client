package com.azuredevid.cassy.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.azuredevid.cassy.R
import com.azuredevid.cassy.core.hardware.AndroidBluetoothEscPosManager
import com.azuredevid.cassy.core.hardware.BluetoothPrinterClient
import com.azuredevid.cassy.core.hardware.EscPosReceiptBuilder
import com.azuredevid.cassy.core.hardware.PairedBluetoothDevice
import com.azuredevid.cassy.core.hardware.PrinterPort9100Manager
import com.azuredevid.cassy.core.hardware.UnifiedEscPosPrinter
import com.azuredevid.cassy.domain.repository.PrinterConfig
import com.azuredevid.cassy.domain.repository.PrinterSettingsRepository
import com.azuredevid.cassy.domain.repository.StorePrinter
import com.azuredevid.cassy.domain.repository.StorePrinterInput
import com.azuredevid.cassy.domain.repository.StorePrinterRepository
import com.azuredevid.cassy.domain.repository.toPrinterConfig
import com.azuredevid.cassy.ui.designsystem.UiText
import com.azuredevid.cassy.ui.designsystem.toUiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The add or edit form of one printer; [id] is null for a new printer. */
@Immutable
data class PrinterEditor(
    val id: String? = null,
    val name: String = "",
    val station: String = "receipt",
    val lanAddress: String = "",
    val paperWidthMm: Int = 80,
    val transportType: String = PrinterConfig.TRANSPORT_LAN,
    val bluetoothMac: String = ""
) {
    val isBluetooth: Boolean
        get() = transportType.equals(PrinterConfig.TRANSPORT_BLUETOOTH, ignoreCase = true)

    val isBluetoothMacValid: Boolean
        get() = AndroidBluetoothEscPosManager.normalizeBluetoothMac(bluetoothMac) != null

    val canSave: Boolean
        get() = name.isNotBlank() && if (isBluetooth) {
            isBluetoothMacValid
        } else {
            station != "receipt" || lanAddress.isNotBlank()
        }
}

@Immutable
data class PrinterSettingsUiState(
    val canManage: Boolean = false,
    val isLoading: Boolean = false,
    val printers: List<StorePrinter> = emptyList(),
    val editor: PrinterEditor? = null,
    val isSaving: Boolean = false,
    val testingId: String? = null,
    val printingTestId: String? = null,
    val messageOk: Boolean? = null,
    val message: UiText? = null,
    val pairedBluetoothDevices: List<PairedBluetoothDevice> = emptyList(),
    val isBluetoothSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val hasBluetoothPermission: Boolean = true,
    val cashDrawerEnabled: Boolean = true
)

/**
 * Printers are configured once on the server and every tablet syncs them. Owners and managers add or
 * edit printers here; other staff see the list read-only. Each load refreshes the local print cache,
 * which the POS keeps using when the server is out of reach.
 */
class PrinterSettingsViewModel(
    private val printers: StorePrinterRepository,
    private val printerSettings: PrinterSettingsRepository,
    private val printerManager: PrinterPort9100Manager,
    private val bluetoothPrinter: BluetoothPrinterClient? = null
) : ViewModel() {

    private val unifiedPrinter = UnifiedEscPosPrinter(printerManager, bluetoothPrinter)

    private val _uiState = MutableStateFlow(PrinterSettingsUiState())
    val uiState: StateFlow<PrinterSettingsUiState> = _uiState.asStateFlow()

    fun load(canManage: Boolean) {
        _uiState.update { it.copy(canManage = canManage, isLoading = true, message = null) }
        refreshBluetoothDevices()
        viewModelScope.launch { refresh() }
    }

    fun openNew() {
        refreshBluetoothDevices()
        openEditor(PrinterEditor())
    }

    fun openEdit(printer: StorePrinter) {
        refreshBluetoothDevices()
        openEditor(
            PrinterEditor(
                id = printer.id,
                name = printer.name,
                station = printer.station,
                lanAddress = printer.lanAddress.orEmpty(),
                paperWidthMm = printer.paperWidthMm,
                transportType = if (printer.isBluetooth) PrinterConfig.TRANSPORT_BLUETOOTH else PrinterConfig.TRANSPORT_LAN,
                bluetoothMac = printer.bluetoothMac.orEmpty()
            )
        )
    }

    fun dismissEditor() {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(editor = null, message = null) }
    }

    fun setName(value: String) = edit { it.copy(name = value) }

    fun setStation(value: String) = edit { it.copy(station = value) }

    fun setTransportType(value: String) {
        val normalized = if (value.equals(PrinterConfig.TRANSPORT_BLUETOOTH, ignoreCase = true)) {
            PrinterConfig.TRANSPORT_BLUETOOTH
        } else {
            PrinterConfig.TRANSPORT_LAN
        }
        edit { current ->
            current.copy(
                transportType = normalized,
                paperWidthMm = if (normalized == PrinterConfig.TRANSPORT_BLUETOOTH && current.id == null && current.bluetoothMac.isBlank()) {
                    58
                } else {
                    current.paperWidthMm
                }
            )
        }
        if (normalized == PrinterConfig.TRANSPORT_BLUETOOTH) {
            refreshBluetoothDevices()
        }
    }

    fun setLanAddress(value: String) = edit { it.copy(lanAddress = value.filter { ch -> ch.isDigit() || ch == '.' || ch == ':' }) }

    fun setBluetoothMac(value: String) = edit {
        val cleaned = value.uppercase().filter { ch -> ch in '0'..'9' || ch in 'A'..'F' || ch == ':' }.take(17)
        it.copy(bluetoothMac = cleaned)
    }

    fun selectPairedDevice(device: PairedBluetoothDevice) = edit { current ->
        current.copy(
            bluetoothMac = device.macAddress,
            name = current.name.ifBlank { device.name.take(50) }
        )
    }

    fun setPaperWidth(value: Int) = edit { it.copy(paperWidthMm = value) }

    fun setCashDrawerEnabled(enabled: Boolean) {
        _uiState.update { it.copy(cashDrawerEnabled = enabled) }
        viewModelScope.launch {
            val current = printerSettings.getConfig()
            printerSettings.saveConfig(current.copy(cashDrawerEnabled = enabled))
        }
    }

    fun refreshBluetoothDevices() {
        val bt = bluetoothPrinter ?: return
        val supported = bt.isBluetoothSupported()
        val hasPerm = bt.hasConnectPermission()
        val enabled = bt.isBluetoothEnabled()
        val devices = if (supported && hasPerm && enabled) {
            bt.listBondedDevices().getOrDefault(emptyList())
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                isBluetoothSupported = supported,
                hasBluetoothPermission = hasPerm,
                isBluetoothEnabled = enabled,
                pairedBluetoothDevices = devices
            )
        }
    }

    fun save() {
        val state = _uiState.value
        val editor = state.editor ?: return
        if (!state.canManage || !editor.canSave || state.isSaving) return
        val input = StorePrinterInput(
            name = editor.name,
            station = editor.station,
            lanAddress = if (editor.isBluetooth) "" else editor.lanAddress,
            paperWidthMm = editor.paperWidthMm,
            transportType = editor.transportType,
            bluetoothMac = if (editor.isBluetooth) editor.bluetoothMac else ""
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, message = null) }
            val result = editor.id?.let { printers.update(it, input) } ?: printers.create(input)
            result
                .onSuccess {
                    _uiState.update { s -> s.copy(isSaving = false, editor = null, message = UiText.res(R.string.printer_msg_saved), messageOk = true) }
                    refresh()
                }
                .onFailure { err ->
                    _uiState.update { s -> s.copy(isSaving = false, message = err.toUiText(R.string.printer_msg_save_failed), messageOk = false) }
                }
        }
    }

    /** Probes either LAN TCP Port 9100 or Bluetooth Classic SPP to verify tablet reachability. */
    fun test(printer: StorePrinter) {
        val endpoint = printer.toEndpointOrNull() ?: return
        if (_uiState.value.testingId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    testingId = printer.id,
                    messageOk = null,
                    message = if (printer.isBluetooth) {
                        UiText.res(R.string.printer_msg_bt_checking, printer.bluetoothMac.orEmpty())
                    } else {
                        UiText.res(R.string.settings_msg_printer_checking, printer.host, printer.port)
                    }
                )
            }
            val result = unifiedPrinter.checkHealth(endpoint)
            val ok = result.health == PrinterPort9100Manager.PrinterHealth.READY
            _uiState.update {
                it.copy(
                    testingId = null,
                    messageOk = ok,
                    message = UiText.res(if (ok) R.string.printer_msg_test_ok else R.string.printer_msg_test_failed, printer.name)
                )
            }
        }
    }

    /** Prints a physical diagnostic slip verifying 58mm/80mm column alignment, charset, and paper cut. */
    fun printTestSlip(printer: StorePrinter) {
        val endpoint = printer.toEndpointOrNull() ?: return
        if (_uiState.value.printingTestId != null || _uiState.value.testingId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    printingTestId = printer.id,
                    messageOk = null,
                    message = UiText.res(R.string.printer_msg_test_slip_sending, printer.name)
                )
            }
            val width = if (printer.paperWidthMm == 58) {
                EscPosReceiptBuilder.PaperWidth.WIDTH_58MM
            } else {
                EscPosReceiptBuilder.PaperWidth.WIDTH_80MM
            }
            val bytes = EscPosReceiptBuilder(width).buildTestSlip(
                printerName = printer.name,
                station = printer.station,
                transportLabel = endpoint.displayLabel
            )
            val result = unifiedPrinter.printRawBytes(endpoint, bytes)
            _uiState.update {
                it.copy(
                    printingTestId = null,
                    messageOk = result.isSuccess,
                    message = UiText.res(
                        if (result.isSuccess) R.string.printer_msg_test_slip_ok else R.string.printer_msg_test_slip_failed,
                        printer.name
                    )
                )
            }
        }
    }

    private suspend fun refresh() {
        val currentLocal = printerSettings.getConfig()
        _uiState.update { it.copy(cashDrawerEnabled = currentLocal.cashDrawerEnabled) }
        val result = if (_uiState.value.canManage) printers.listAll() else printers.listForTablet()
        result
            .onSuccess { list ->
                val merged = list.toPrinterConfig().copy(cashDrawerEnabled = currentLocal.cashDrawerEnabled)
                printerSettings.saveConfig(merged)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        printers = list,
                        cashDrawerEnabled = merged.cashDrawerEnabled
                    )
                }
            }
            .onFailure { err ->
                _uiState.update { it.copy(isLoading = false, messageOk = false, message = err.toUiText(R.string.printer_msg_load_failed)) }
            }
    }

    private fun openEditor(editor: PrinterEditor) {
        if (!_uiState.value.canManage) return
        _uiState.update { it.copy(editor = editor, message = null) }
    }

    private fun edit(change: (PrinterEditor) -> PrinterEditor) {
        _uiState.update { state -> state.editor?.let { state.copy(editor = change(it)) } ?: state }
    }
}
