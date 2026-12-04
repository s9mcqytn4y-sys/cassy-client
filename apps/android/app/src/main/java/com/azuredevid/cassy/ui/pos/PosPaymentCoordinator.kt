package com.azuredevid.cassy.ui.pos

import com.azuredevid.cassy.R
import com.azuredevid.cassy.core.audio.CassyAudioCue
import com.azuredevid.cassy.core.audio.CassySoundPlayer
import com.azuredevid.cassy.core.hardware.BluetoothPrinterClient
import com.azuredevid.cassy.core.hardware.PrinterPort9100Manager
import com.azuredevid.cassy.core.hardware.UnifiedEscPosPrinter
import com.azuredevid.cassy.data.model.OrderQuote
import com.azuredevid.cassy.domain.model.CreatePosOrderInput
import com.azuredevid.cassy.domain.model.CreatePosOrderItemInput
import com.azuredevid.cassy.domain.model.InitiatePosPaymentInput
import com.azuredevid.cassy.domain.model.PosOrder
import com.azuredevid.cassy.domain.repository.PosOrderRepository
import com.azuredevid.cassy.domain.repository.PrinterConfig
import com.azuredevid.cassy.domain.repository.PrinterSettingsRepository
import com.azuredevid.cassy.ui.designsystem.UiText
import com.azuredevid.cassy.ui.designsystem.toUiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Coordinates order creation, cash and dynamic QRIS payment initiation, polling checks, and split share advancement.
 */
internal class PosPaymentCoordinator(
    private val posOrderRepository: PosOrderRepository,
    private val printerSettings: PrinterSettingsRepository,
    private val printerManager: PrinterPort9100Manager,
    private val printDispatcher: PosPrintDispatcher,
    private val tabCoordinator: PosTabCoordinator,
    private val soundPlayer: CassySoundPlayer?,
    private val bluetoothPrinter: BluetoothPrinterClient? = null,
    private val offlineSyncCoordinator: com.azuredevid.cassy.data.local.OfflineSyncCoordinator? = null,
    private val storeSlugProvider: () -> String? = { null },
    private val cashierIdProvider: () -> String? = { null }
) {
    private val unifiedPrinter = UnifiedEscPosPrinter(printerManager, bluetoothPrinter)

    suspend fun ensureOrderCreated(
        stateFlow: MutableStateFlow<PosUiState>,
        snapshot: PosUiState,
        quote: OrderQuote
    ): Result<PosOrder> {
        val existing = snapshot.pendingOrder
        if (existing != null) {
            return Result.success(existing)
        }
        if (snapshot.tableId != null) {
            return tabCoordinator.closeTab(stateFlow, snapshot) { repo, tabId -> repo.closeTab(tabId) }
        }
        val key = snapshot.pendingOrderIdempotencyKey ?: UUID.randomUUID().toString()
        val channel = snapshot.selectedSalesChannel
        val orderTypeApi = if (channel != null || snapshot.orderType != "DINE-IN") "takeaway" else "dine_in"
        val extRef = snapshot.externalOrderRef.trim().ifBlank { null }
        val customer = snapshot.customerName.trim().ifBlank {
            when {
                channel != null && extRef != null -> "${channel.name} #$extRef"
                channel != null -> channel.name
                orderTypeApi == "dine_in" && snapshot.tableName.isNotBlank() -> "Tamu ${snapshot.tableName}"
                else -> "Pelanggan Walk-In"
            }
        }
        val result = posOrderRepository.createOrder(
            CreatePosOrderInput(
                idempotencyKey = key,
                tableNumber = if (orderTypeApi == "dine_in") snapshot.tableName.ifBlank { null } else null,
                customerName = customer,
                customerPhone = snapshot.matchedCustomerStamps?.phone?.ifBlank { null },
                orderType = orderTypeApi,
                salesChannelId = snapshot.selectedSalesChannelId,
                externalOrderRef = extRef,
                expectedTotal = quote.totalAmount,
                expectedQuoteFingerprint = quote.quoteFingerprint.ifBlank { null },
                items = snapshot.cart.map {
                    CreatePosOrderItemInput(
                        productId = it.product.id,
                        quantity = it.quantity,
                        notes = it.notes,
                        variantId = it.variantId
                    )
                }
            )
        )
        result.onSuccess { created ->
            stateFlow.update { it.copy(pendingOrder = created, pendingOrderIdempotencyKey = key) }
        }
        return result
    }

    suspend fun submitCashPayment(
        stateFlow: MutableStateFlow<PosUiState>,
        snapshot: PosUiState,
        quote: OrderQuote,
        tenderedAmount: Long,
        drawerId: String?,
        onClearCart: (String) -> Unit,
        onEffect: suspend (PosUiEffect) -> Unit,
        // Non-null settles by EDC (card on the store's own terminal) instead of cash: no tendered amount, no change.
        edcReference: String? = null
    ) {
        val isEdc = edcReference != null
        val paymentLabel = if (isEdc) "EDC" else "TUNAI"
        val failedMessage = if (isEdc) R.string.pos_msg_edc_failed else R.string.pos_msg_cash_failed
        stateFlow.update { it.copy(isSubmittingOrder = true, settlementError = null) }
        val order = ensureOrderCreated(stateFlow, snapshot, quote).getOrElse { err ->
            val isOfflineNetwork = err is java.io.IOException ||
                (err is com.azuredevid.cassy.domain.error.DomainException &&
                    err.error is com.azuredevid.cassy.domain.error.DomainError.NetworkUnavailable)
            val storeSlug = storeSlugProvider()?.trim()
            val coordinator = offlineSyncCoordinator
            if (isOfflineNetwork &&
                coordinator != null &&
                !storeSlug.isNullOrBlank() &&
                snapshot.tableId == null &&
                snapshot.selectedSalesChannelId == null &&
                snapshot.tabSplits.isEmpty() &&
                snapshot.cart.isNotEmpty()
            ) {
                val orderTypeApi = if (snapshot.orderType == "DINE-IN") "dine_in" else "takeaway"
                val customer = snapshot.customerName.trim().ifBlank { "Pelanggan Walk-In" }
                val queued = com.azuredevid.cassy.core.coroutines.runCatchingCancellable {
                    coordinator.enqueueCashOrder(
                        storeSlug = storeSlug,
                        orderType = orderTypeApi,
                        tableNumber = if (orderTypeApi == "dine_in") snapshot.tableName.ifBlank { null } else null,
                        customerName = customer,
                        items = snapshot.cart.map {
                            com.azuredevid.cassy.data.local.OfflineOrderItemPayload(
                                productId = it.product.id,
                                quantity = it.quantity,
                                notes = it.notes,
                                variantId = it.variantId
                            )
                        },
                        cashReceivedIdr = tenderedAmount,
                        cashierId = cashierIdProvider()
                    )
                }
                queued.onSuccess { entity ->
                    val config = printerSettings.getConfig()
                    val cashierEndpoint = config.cashierEndpoint()
                    if (config.cashDrawerEnabled && cashierEndpoint != null) {
                        unifiedPrinter.openCashDrawer(cashierEndpoint)
                    }
                    onClearCart(entity.clientOrderId)
                    val shortRef = "OFF-${entity.clientOrderId.take(6).uppercase()}"
                    soundPlayer?.play(CassyAudioCue.ORDER_PAID)
                    onEffect(PosUiEffect.CashPaymentCompleted(shortRef))
                    onEffect(PosUiEffect.ShowToast(UiText.res(R.string.pos_msg_cash_done, shortRef)))
                    return
                }
            }
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(R.string.pos_msg_order_send_failed)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(R.string.pos_msg_order_send_failed)))
            return
        }

        posOrderRepository.initiatePayment(
            InitiatePosPaymentInput(
                orderId = order.id,
                idempotencyKey = UUID.randomUUID().toString(),
                method = if (isEdc) "edc" else "cash",
                cashTenderedAmount = tenderedAmount.takeUnless { isEdc },
                drawerId = drawerId,
                splitId = stateFlow.value.pendingSplitId,
                reconciliationRef = edcReference
            )
        ).onSuccess { res ->
            val settledOrder = res.order ?: order
            val config = printerSettings.getConfig()
            val cashierEndpoint = config.cashierEndpoint()
            if (res.openDrawer && config.cashDrawerEnabled && cashierEndpoint != null) {
                unifiedPrinter.openCashDrawer(cashierEndpoint)
            }
            if (!settlesWholeBill(stateFlow.value, settledOrder)) {
                advanceToNextSplit(
                    stateFlow = stateFlow,
                    paymentLabel = paymentLabel,
                    cashTenderedIdr = if (isEdc) null else res.payment.cashTenderedAmount ?: tenderedAmount,
                    changeIdr = res.payment.changeGivenAmount,
                    onEffect = onEffect
                )
                return@onSuccess
            }
            printLastShareReceipt(
                snapshot = stateFlow.value,
                paymentLabel = paymentLabel,
                cashTenderedIdr = if (isEdc) null else res.payment.cashTenderedAmount ?: tenderedAmount,
                changeIdr = res.payment.changeGivenAmount,
                config = config
            )
            val hasFailover = printDispatcher.dispatchReceiptsAndKitchenTickets(
                state = snapshot,
                order = settledOrder,
                cartSnapshot = snapshot.cart,
                tableLabel = printDispatcher.resolveTableLabel(snapshot),
                paymentLabel = paymentLabel,
                cashTenderedIdr = if (isEdc) null else res.payment.cashTenderedAmount ?: tenderedAmount,
                changeIdr = if (isEdc) null else res.payment.changeGivenAmount ?: (tenderedAmount - settledOrder.totalAmount).coerceAtLeast(0L),
                roundingIdr = res.payment.roundingAmount ?: 0L,
                config = config,
                roundNumber = snapshot.dineInRound
            )
            if (hasFailover) {
                stateFlow.update { it.copy(failoverAlert = UiText.res(R.string.pos_msg_station_failover)) }
            }
            onClearCart(settledOrder.id)
            val orderNo = settledOrder.orderNumber.ifBlank { order.id.takeLast(8).uppercase() }
            soundPlayer?.play(CassyAudioCue.ORDER_PAID)
            onEffect(PosUiEffect.CashPaymentCompleted(orderNo))
            onEffect(PosUiEffect.ShowToast(UiText.res(R.string.pos_msg_cash_done, orderNo)))
        }.onFailure { err ->
            soundPlayer?.play(CassyAudioCue.SOFT_ERROR)
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(failedMessage)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(failedMessage)))
        }
    }

    /**
     * Settles an external platform delivery order (GoFood, GrabFood, ShopeeFood) via `method = "platform"`
     * with mandatory `reconciliation_ref` without touching the cash drawer ledger.
     */
    suspend fun submitPlatformPayment(
        stateFlow: MutableStateFlow<PosUiState>,
        snapshot: PosUiState,
        quote: OrderQuote,
        drawerId: String?,
        onClearCart: (String) -> Unit,
        onEffect: suspend (PosUiEffect) -> Unit
    ) {
        val channel = snapshot.selectedSalesChannel ?: return
        val reconciliationRef = snapshot.externalOrderRef.trim()
        if (reconciliationRef.isBlank()) {
            onEffect(
                PosUiEffect.ShowToast(
                    UiText.res(R.string.pos_msg_platform_ref_required),
                    com.azuredevid.cassy.ui.designsystem.CassyToastTone.WARNING
                )
            )
            return
        }
        stateFlow.update { it.copy(isSubmittingOrder = true, settlementError = null) }
        val order = ensureOrderCreated(stateFlow, snapshot, quote).getOrElse { err ->
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(R.string.pos_msg_order_send_failed)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(R.string.pos_msg_order_send_failed), com.azuredevid.cassy.ui.designsystem.CassyToastTone.ERROR))
            return
        }

        posOrderRepository.initiatePayment(
            InitiatePosPaymentInput(
                orderId = order.id,
                idempotencyKey = UUID.randomUUID().toString(),
                method = "platform",
                drawerId = drawerId,
                reconciliationRef = reconciliationRef
            )
        ).onSuccess { res ->
            val settledOrder = res.order ?: order
            val config = printerSettings.getConfig()
            val hasFailover = printDispatcher.dispatchReceiptsAndKitchenTickets(
                state = snapshot,
                order = settledOrder,
                cartSnapshot = snapshot.cart,
                tableLabel = printDispatcher.resolveTableLabel(snapshot),
                paymentLabel = "${channel.name.uppercase()} ($reconciliationRef)",
                cashTenderedIdr = null,
                changeIdr = null,
                roundingIdr = 0L,
                config = config,
                roundNumber = snapshot.dineInRound
            )
            if (hasFailover) {
                stateFlow.update { it.copy(failoverAlert = UiText.res(R.string.pos_msg_station_failover)) }
            }
            onClearCart(settledOrder.id)
            val orderNo = settledOrder.orderNumber.ifBlank { order.id.takeLast(8).uppercase() }
            soundPlayer?.play(CassyAudioCue.ORDER_PAID)
            onEffect(PosUiEffect.CashPaymentCompleted(orderNo))
            onEffect(
                PosUiEffect.ShowToast(
                    UiText.res(R.string.pos_msg_platform_paid, channel.name, orderNo),
                    com.azuredevid.cassy.ui.designsystem.CassyToastTone.SUCCESS
                )
            )
        }.onFailure { err ->
            soundPlayer?.play(CassyAudioCue.SOFT_ERROR)
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(R.string.pos_msg_platform_failed)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(R.string.pos_msg_platform_failed), com.azuredevid.cassy.ui.designsystem.CassyToastTone.ERROR))
        }
    }

    suspend fun startQrisPayment(
        stateFlow: MutableStateFlow<PosUiState>,
        snapshot: PosUiState,
        quote: OrderQuote,
        drawerId: String?,
        onStartPolling: () -> Unit,
        onCancelPolling: () -> Unit,
        onClearCart: (String) -> Unit,
        onEffect: suspend (PosUiEffect) -> Unit
    ) {
        stateFlow.update { it.copy(isSubmittingOrder = true, settlementError = null) }
        val order = ensureOrderCreated(stateFlow, snapshot, quote).getOrElse { err ->
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(R.string.pos_msg_qris_order_failed)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(R.string.pos_msg_qris_order_failed)))
            return
        }

        posOrderRepository.initiatePayment(
            InitiatePosPaymentInput(
                orderId = order.id,
                idempotencyKey = UUID.randomUUID().toString(),
                method = "qris",
                drawerId = drawerId,
                splitId = stateFlow.value.pendingSplitId
            )
        ).onSuccess { res ->
            val updatedOrder = res.order ?: order
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    pendingOrder = updatedOrder,
                    activeQrisPayment = res.payment,
                    qrisLastCheckedAt = null,
                    qrisStatusUnavailable = false
                )
            }
            if (updatedOrder.paymentStatus.equals("paid", ignoreCase = true) ||
                res.payment.status.equals("settled", ignoreCase = true)
            ) {
                finalizeQrisSettlement(
                    stateFlow = stateFlow,
                    order = updatedOrder,
                    onCancelPolling = onCancelPolling,
                    onClearCart = onClearCart,
                    onEffect = onEffect
                )
            } else {
                onStartPolling()
            }
        }.onFailure { err ->
            stateFlow.update {
                it.copy(
                    isSubmittingOrder = false,
                    settlementError = err.toUiText(R.string.pos_msg_qris_bill_failed)
                )
            }
            onEffect(PosUiEffect.ShowToast(err.toUiText(R.string.pos_msg_qris_bill_failed)))
        }
    }

    suspend fun checkQrisStatusOnce(
        stateFlow: MutableStateFlow<PosUiState>,
        onCancelPolling: () -> Unit,
        onClearCart: (String) -> Unit,
        onEffect: suspend (PosUiEffect) -> Unit
    ) {
        val snapshot = stateFlow.value
        val order = snapshot.pendingOrder ?: return
        val attempt = snapshot.activeQrisPayment ?: return
        if (snapshot.isCheckingQrisStatus) return
        stateFlow.update { it.copy(isCheckingQrisStatus = true) }
        posOrderRepository.getOrder(order.id)
            .onSuccess { detail ->
                if (stateFlow.value.activeQrisPayment?.id != attempt.id) return@onSuccess
                val updatedAttempt = detail.payments.firstOrNull { it.id == attempt.id }
                stateFlow.update {
                    it.copy(
                        isCheckingQrisStatus = false,
                        pendingOrder = detail.order,
                        activeQrisPayment = attempt.copy(status = updatedAttempt?.status ?: attempt.status),
                        qrisLastCheckedAt = System.currentTimeMillis(),
                        qrisStatusUnavailable = false
                    )
                }
                val paid = detail.order.paymentStatus.equals("paid", ignoreCase = true) ||
                    updatedAttempt?.status?.lowercase() in setOf("settled", "paid")
                if (paid) {
                    finalizeQrisSettlement(
                        stateFlow = stateFlow,
                        order = detail.order,
                        onCancelPolling = onCancelPolling,
                        onClearCart = onClearCart,
                        onEffect = onEffect
                    )
                }
            }
            .onFailure {
                stateFlow.update {
                    if (it.activeQrisPayment?.id != attempt.id) it
                    else it.copy(isCheckingQrisStatus = false, qrisStatusUnavailable = true)
                }
            }
    }

    private suspend fun finalizeQrisSettlement(
        stateFlow: MutableStateFlow<PosUiState>,
        order: PosOrder,
        onCancelPolling: () -> Unit,
        onClearCart: (String) -> Unit,
        onEffect: suspend (PosUiEffect) -> Unit
    ) {
        if (!settlesWholeBill(stateFlow.value, order)) {
            onCancelPolling()
            advanceToNextSplit(
                stateFlow = stateFlow,
                paymentLabel = "QRIS",
                onEffect = onEffect
            )
            return
        }
        val snapshot = stateFlow.value
        val config = printerSettings.getConfig()
        printLastShareReceipt(snapshot, paymentLabel = "QRIS", cashTenderedIdr = null, changeIdr = null, config = config)
        val hasFailover = printDispatcher.dispatchReceiptsAndKitchenTickets(
            state = snapshot,
            order = order,
            cartSnapshot = snapshot.cart,
            tableLabel = printDispatcher.resolveTableLabel(snapshot),
            paymentLabel = "QRIS DINAMIS",
            cashTenderedIdr = null,
            changeIdr = null,
            roundingIdr = 0L,
            config = config,
            roundNumber = snapshot.dineInRound
        )
        if (hasFailover) {
            stateFlow.update { it.copy(failoverAlert = UiText.res(R.string.pos_msg_station_failover)) }
        }
        onClearCart(order.id)
        val orderNo = order.orderNumber.ifBlank { order.id.takeLast(8).uppercase() }
        soundPlayer?.play(CassyAudioCue.ORDER_PAID)
        onEffect(PosUiEffect.QrisPaymentCompleted(orderNo))
        onEffect(PosUiEffect.ShowToast(UiText.res(R.string.pos_msg_qris_paid, orderNo)))
    }

    /**
     * The share that settles a split bill gets its own receipt too (OPS-04, S5-Q1), then the full receipt.
     * No-op when the bill was not split.
     */
    private suspend fun printLastShareReceipt(
        snapshot: PosUiState,
        paymentLabel: String,
        cashTenderedIdr: Long?,
        changeIdr: Long?,
        config: PrinterConfig
    ) {
        val share = snapshot.selectedSplit ?: return
        printDispatcher.printShareReceipt(snapshot, share, paymentLabel, cashTenderedIdr, changeIdr, config)
    }

    private fun settlesWholeBill(state: PosUiState, order: PosOrder): Boolean {
        return order.paymentStatus.equals("paid", ignoreCase = true) ||
            state.tabSplits.none { !it.isPaid && it.id != state.pendingSplitId }
    }

    private suspend fun advanceToNextSplit(
        stateFlow: MutableStateFlow<PosUiState>,
        paymentLabel: String,
        cashTenderedIdr: Long? = null,
        changeIdr: Long? = null,
        onEffect: suspend (PosUiEffect) -> Unit
    ) {
        val state = stateFlow.value
        val paid = state.selectedSplit ?: return
        printDispatcher.printShareReceipt(
            state = state,
            share = paid,
            paymentLabel = paymentLabel,
            cashTenderedIdr = cashTenderedIdr,
            changeIdr = changeIdr,
            config = printerSettings.getConfig()
        )
        val splits = state.tabSplits.map {
            if (it.id == paid.id) it.copy(status = "paid", paidAmount = it.totalAmount) else it
        }
        stateFlow.update {
            it.copy(
                tabSplits = splits,
                pendingSplitId = splits.firstOrNull { split -> !split.isPaid }?.id,
                showCashModal = false,
                showEdcModal = false,
                isSubmittingOrder = false,
                activeQrisPayment = null,
                isCheckingQrisStatus = false,
                settlementError = null
            )
        }
        soundPlayer?.play(CassyAudioCue.ORDER_PAID)
        onEffect(PosUiEffect.ShowToast(UiText.res(R.string.pos_msg_split_paid, paid.number)))
    }
}
