package com.azuredevid.cassy.ui.pos

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.azuredevid.cassy.R
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.OrderQuoteItem
import com.azuredevid.cassy.data.model.OrderQuoteRequest
import com.azuredevid.cassy.domain.model.PosOrderItem
import com.azuredevid.cassy.ui.designsystem.CassyDimens
import com.azuredevid.cassy.ui.designsystem.CassySnackbarHost
import com.azuredevid.cassy.ui.designsystem.CassyToastTone
import com.azuredevid.cassy.ui.designsystem.showCassySnackbar
import com.azuredevid.cassy.ui.pos.components.PosCatalogGrid
import com.azuredevid.cassy.ui.pos.components.PosMobilePortraitLayout
import com.azuredevid.cassy.ui.pos.components.PosNavRail
import com.azuredevid.cassy.ui.pos.components.PosOrderSummaryPanel
import com.azuredevid.cassy.ui.pos.components.PosTabSplitSection
import com.azuredevid.cassy.ui.pos.split.SplitSettlementEffect
import com.azuredevid.cassy.ui.pos.split.SplitSettlementViewModel
import com.azuredevid.cassy.ui.shift.ShiftUiEffect
import com.azuredevid.cassy.ui.shift.ShiftViewModel
import com.azuredevid.cassy.ui.shift.components.ShiftStatusBanner
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.text.NumberFormat
import java.util.Locale

@Immutable
data class CartItem(
    val product: CatalogProduct,
    val quantity: Int = 1,
    val notes: String = "",
    val variantId: String? = null,
    val variantName: String = "",
    val unitPriceIdr: Long = product.basePriceIdr,
    val isSentToKitchen: Boolean = false,
    /** Server lines of an open tab behind this sent row; a void targets one of them by id. */
    val sentLines: List<PosOrderItem> = emptyList()
)

/**
 * Modular 10%-55%-35% landscape POS screen for tablets with unified Cassy snackbar feedback.
 */
@Composable
fun PosLandscapeScreen(
    posViewModel: PosViewModel = koinViewModel(),
    shiftViewModel: ShiftViewModel = koinViewModel(),
    serviceRequestViewModel: ServiceRequestViewModel = koinViewModel(),
    tabItemVoidViewModel: TabItemVoidViewModel = koinViewModel(),
    splitViewModel: SplitSettlementViewModel = koinViewModel(),
    onOpenDrawerKick: () -> Unit = {},
    onNavigateToSettings: () -> Unit,
    onNavigateToCatalog: () -> Unit = {},
    onNavigateToKds: () -> Unit = {},
    onNavigateToTables: () -> Unit = {},
    onNavigateToTvQueue: () -> Unit = {},
    onNavigateToPairing: () -> Unit = {},
    splitBillEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val rupiahFormat = remember { NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")) }
    var showDigitalReceiptModal by rememberSaveable { mutableStateOf(false) }
    var showRefundOrderModal by rememberSaveable { mutableStateOf(false) }
    var variantPickerProductId by rememberSaveable { mutableStateOf<String?>(null) }

    val posState by posViewModel.uiState.collectAsStateWithLifecycle()
    val shiftState by shiftViewModel.uiState.collectAsStateWithLifecycle()
    val serviceState by serviceRequestViewModel.uiState.collectAsStateWithLifecycle()
    val voidState by tabItemVoidViewModel.uiState.collectAsStateWithLifecycle()
    val splitState by splitViewModel.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        var firstStart = true
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                if (firstStart) {
                    firstStart = false
                } else {
                    posViewModel.loadInitialData()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(tabItemVoidViewModel) {
        tabItemVoidViewModel.voided.collect { result ->
            posViewModel.applyTabOrder(result.tab)
            snackbarHostState.showCassySnackbar(
                message = context.getString(R.string.tab_void_msg_done, result.itemName),
                tone = CassyToastTone.SUCCESS
            )
        }
    }

    // A sent row of an open tab is voided line by line from its newest round; unsent rows just shrink.
    val handleDecrease: (CartItem) -> Unit = { item ->
        val tabId = posState.activeTabId
        val line = item.sentLines.lastOrNull()
        if (!item.isSentToKitchen) {
            posViewModel.decreaseCartItem(item)
        } else if (tabId != null && line != null && posState.pendingSplitId == null) {
            tabItemVoidViewModel.open(tabId, line, item.product.name)
        }
    }
    val handleProductSelected: (CatalogProduct) -> Unit = { product ->
        val availableVariants = product.variants.filter { it.available }
        if (availableVariants.size > 1) {
            variantPickerProductId = product.id
        } else {
            posViewModel.addProductToCart(product, availableVariants.firstOrNull())
        }
    }

    LaunchedEffect(serviceRequestViewModel) {
        serviceRequestViewModel.errors.collect { message ->
            snackbarHostState.showCassySnackbar(message = message.asString(context), tone = CassyToastTone.ERROR)
        }
    }

    LaunchedEffect(posState.splitOrderId) {
        posState.splitOrderId?.let { splitViewModel.open(it) }
    }

    LaunchedEffect(splitViewModel) {
        splitViewModel.effects.collect { effect ->
            when (effect) {
                is SplitSettlementEffect.OpenDrawer -> posViewModel.kickDrawerForSplitCash()
                is SplitSettlementEffect.BillSettled -> {
                    splitViewModel.close()
                    posViewModel.onSplitBillSettled(effect.order)
                }
            }
        }
    }

    LaunchedEffect(shiftViewModel) {
        shiftViewModel.effects.collect { effect ->
            when (effect) {
                is ShiftUiEffect.ShowToast -> {
                    snackbarHostState.showCassySnackbar(
                        message = effect.message.asString(context),
                        tone = effect.tone
                    )
                }
                is ShiftUiEffect.PromptOpenShift -> shiftViewModel.openShiftModal()
                is ShiftUiEffect.ShiftOpenedSuccessfully -> Unit
                is ShiftUiEffect.ShiftClosedSuccessfully -> Unit
            }
        }
    }

    LaunchedEffect(posViewModel) {
        posViewModel.effects.collect { effect ->
            when (effect) {
                is PosUiEffect.ShowToast -> {
                    snackbarHostState.showCassySnackbar(
                        message = effect.message.asString(context),
                        tone = effect.tone
                    )
                }
                is PosUiEffect.CashPaymentCompleted -> shiftViewModel.loadCurrentShift()
                is PosUiEffect.QrisPaymentCompleted -> shiftViewModel.loadCurrentShift()
                is PosUiEffect.DigitalReceiptSent -> Unit
            }
        }
    }

    val categories: List<Pair<String, String>> = remember(posState.categories, context) {
        listOf("all" to context.getString(R.string.category_all)) +
            posState.categories.map { it.id to it.name }
    }
    val displayedProducts = remember(posState.allProducts, posState.selectedCategoryId, posState.searchQuery) {
        posState.displayedProducts
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { CassySnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val totalWidth = maxWidth
                val handleOpenDrawerKick: () -> Unit = {
                    if (posState.isPrinterConfigured) {
                        posViewModel.kickDrawerManual()
                    } else {
                        onOpenDrawerKick()
                    }
                }
                val handleSendToKitchen: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_kitchen),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.sendToKitchen()
                    }
                }
                val splitSection: @Composable () -> Unit = {
                    // With split_bill off a tab that was already split stays payable per share.
                    val canShow = splitBillEnabled || posState.tabSplits.size > 1
                    if (posState.tableId != null && posState.cart.isNotEmpty() && canShow) {
                        PosTabSplitSection(
                            splitCount = posState.tabSplitCount,
                            splits = posState.tabSplits,
                            selectedSplitId = posState.pendingSplitId,
                            // A bill closed as one share can no longer be divided here.
                            isBusy = posState.isCartLocked || (posState.pendingOrder != null && posState.tabSplits.size < 2),
                            rupiahFormat = rupiahFormat,
                            onSplitCountChange = posViewModel::setTabSplitCount,
                            onSplit = posViewModel::splitTab,
                            onSelectSplit = posViewModel::selectSplit,
                            canSplitByItem = posState.canSplitByItem,
                            onSplitByItem = posViewModel::openItemSplit
                        )
                    }
                }
                val handleOpenCashModal: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_payment),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.openCashModal()
                    }
                }
                val handleOpenEdcModal: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_payment),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.openEdcModal()
                    }
                }
                val handleOpenQrisModal: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_payment),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.startQrisPayment(shiftState.currentShift?.drawerId)
                    }
                }
                val handleOpenSplitBill: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_payment),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.startSplitBill()
                    }
                }
                val handleSubmitPlatformPayment: () -> Unit = {
                    if (!shiftState.isShiftOpen) {
                        scope.launch {
                            snackbarHostState.showCassySnackbar(
                                message = context.getString(R.string.shift_required_for_payment),
                                tone = CassyToastTone.WARNING
                            )
                        }
                        shiftViewModel.openShiftModal()
                    } else {
                        posViewModel.submitPlatformPayment(shiftState.currentShift?.drawerId)
                    }
                }

                if (totalWidth >= CassyDimens.PosThreeColumnBreakpoint) {
                    val catalogWidth = totalWidth - CassyDimens.PosRailWidth - CassyDimens.PosOrderPanelWidth - 2.dp
                    val orderWidth = CassyDimens.PosOrderPanelWidth

                    Row(modifier = Modifier.fillMaxSize()) {
                        PosNavRail(
                            isPrinterOnline = posState.isPrinterConfigured,
                            onNavigateToSettings = onNavigateToSettings,
                            onNavigateToCatalog = onNavigateToCatalog,
                            onNavigateToKds = onNavigateToKds,
                            onNavigateToTables = onNavigateToTables,
                            onNavigateToTvQueue = onNavigateToTvQueue,
                            onNavigateToPairing = onNavigateToPairing
                        )

                        VerticalDivider(color = MaterialTheme.colorScheme.outline)

                        Column(
                            modifier = Modifier
                                .width(catalogWidth)
                                .fillMaxHeight()
                        ) {
                            ShiftStatusBanner(
                                isShiftOpen = shiftState.isShiftOpen,
                                currentShift = shiftState.currentShift,
                                onOpenShiftClick = { shiftViewModel.openShiftModal() },
                                onXReportClick = { shiftViewModel.openXReportModal() },
                                onCashMovementClick = { shiftViewModel.openCashMovementModal() },
                                onCloseShiftClick = { shiftViewModel.openCloseShiftModal() },
                                onAddShiftToCalendarClick = {
                                    val shift = shiftState.currentShift
                                    val nowMs = System.currentTimeMillis()
                                    val title = context.getString(
                                        R.string.shift_calendar_event_title,
                                        posState.storeName.ifBlank { "Cassy POS" },
                                        shift?.openedByName?.ifBlank { posState.cashierName }.orEmpty()
                                    )
                                    val intent = Intent(Intent.ACTION_INSERT).apply {
                                        data = CalendarContract.Events.CONTENT_URI
                                        putExtra(CalendarContract.Events.TITLE, title)
                                        putExtra(CalendarContract.Events.DESCRIPTION, "Shift ID: ${shift?.id.orEmpty()}")
                                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, nowMs)
                                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, nowMs + 8L * 3600_000L)
                                    }
                                    runCatching { context.startActivity(intent) }.onFailure {
                                        scope.launch {
                                            snackbarHostState.showCassySnackbar(
                                                message = context.getString(R.string.shift_msg_calendar_unavailable),
                                                tone = CassyToastTone.WARNING
                                            )
                                        }
                                    }
                                }
                            )

                            PosCatalogGrid(
                                gridWidth = catalogWidth,
                                categories = categories,
                                selectedCategoryId = posState.selectedCategoryId,
                                onCategorySelected = { posViewModel.selectCategory(it) },
                                displayedProducts = displayedProducts,
                                searchQuery = posState.searchQuery,
                                onSearchQueryChange = { posViewModel.updateSearchQuery(it) },
                                isLoadingCatalog = posState.isLoadingCatalog,
                                catalogError = posState.catalogError?.asString(),
                                onRetryCatalog = { posViewModel.loadInitialData() },
                                onProductSelected = handleProductSelected,
                                rupiahFormat = rupiahFormat,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        VerticalDivider(color = MaterialTheme.colorScheme.outline)

                        PosOrderSummaryPanel(
                            panelWidth = orderWidth,
                            tableName = posState.tableName,
                            orderType = posState.orderType,
                            onTableNameChanged = { posViewModel.updateTableName(it) },
                            onToggleOrderType = { posViewModel.toggleOrderType() },
                            cart = posState.cart,
                            isCartLocked = posState.isCartLocked,
                            isShiftOpen = shiftState.isShiftOpen,
                            isSubmittingOrder = posState.isSubmittingOrder,
                            onIncreaseQuantity = { item -> posViewModel.increaseCartItem(item) },
                            onDecreaseQuantity = handleDecrease,
                            quote = posState.quote,
                            isOffline = posState.isOffline,
                            quoteError = posState.quoteError?.asString(),
                            rupiahFormat = rupiahFormat,
                            onOpenDrawerKick = handleOpenDrawerKick,
                            onSendToKitchen = handleSendToKitchen,
                            onOpenCashModal = handleOpenCashModal,
                            onOpenQrisModal = handleOpenQrisModal,
                            onOpenEdcModal = handleOpenEdcModal,
                            failoverWarning = posState.failoverAlert?.asString(),
                            onReprintStations = { posViewModel.reprintStations() },
                            tables = posState.tables,
                            isLoadingTables = posState.isLoadingTables,
                            selectedTableId = posState.tableId,
                            onOpenTableBoard = { posViewModel.loadTables() },
                            onTableSelected = { posViewModel.selectTable(it) },
                            splitSection = splitSection,
                            splitBillEnabled = splitBillEnabled,
                            canReopenClosedTab = posState.canReopenClosedTab,
                            hasLastSettledOrder = !posState.lastSettledOrderId.isNullOrBlank(),
                            lastSettledNeedsServe = posState.lastSettledNeedsServe,
                            onReopenClosedTab = { posViewModel.reopenClosedTab() },
                            onParkTab = { posViewModel.parkActiveTab() },
                            onServeLastOrder = { posViewModel.serveLastSettledOrder() },
                            onOpenDigitalReceipt = { showDigitalReceiptModal = true },
                            onOpenRefundOrder = { showRefundOrderModal = true },
                            onCloseTableSession = { posViewModel.closeFloorSession(it) },
                            onMoveTableSession = { s, t -> posViewModel.moveFloorSession(s, t) },
                            onMergeTableSession = { s, target -> posViewModel.mergeFloorSession(s, target) },
                            onSplitTableSession = { s, t -> posViewModel.splitFloorSession(s, t) },
                            onExtendTableSession = { s, mins -> posViewModel.extendFloorSession(s, mins) },
                            onOpenSplitBill = handleOpenSplitBill,
                            onOpenOpenBills = { splitViewModel.showOpenBills() },
                            salesChannels = posState.salesChannels,
                            selectedSalesChannelId = posState.selectedSalesChannelId,
                            externalOrderRef = posState.externalOrderRef,
                            onSelectSalesChannel = { posViewModel.selectSalesChannel(it) },
                            onExternalOrderRefChanged = { posViewModel.updateExternalOrderRef(it) },
                            onSubmitPlatformPayment = handleSubmitPlatformPayment
                        )
                    }
                } else {
                    PosMobilePortraitLayout(
                        totalWidth = totalWidth,
                        categories = categories,
                        selectedCategoryId = posState.selectedCategoryId,
                        onCategorySelected = { posViewModel.selectCategory(it) },
                        displayedProducts = displayedProducts,
                        searchQuery = posState.searchQuery,
                        onSearchQueryChange = { posViewModel.updateSearchQuery(it) },
                        isLoadingCatalog = posState.isLoadingCatalog,
                        catalogError = posState.catalogError?.asString(),
                        onRetryCatalog = { posViewModel.loadInitialData() },
                        onProductSelected = handleProductSelected,
                        isPrinterOnline = posState.isPrinterConfigured,
                        isShiftOpen = shiftState.isShiftOpen,
                        currentShift = shiftState.currentShift,
                        onOpenShiftClick = { shiftViewModel.openShiftModal() },
                        onXReportClick = { shiftViewModel.openXReportModal() },
                        onCashMovementClick = { shiftViewModel.openCashMovementModal() },
                        onCloseShiftClick = { shiftViewModel.openCloseShiftModal() },
                        tableName = posState.tableName,
                        orderType = posState.orderType,
                        onTableNameChanged = { posViewModel.updateTableName(it) },
                        onToggleOrderType = { posViewModel.toggleOrderType() },
                        cart = posState.cart,
                        isCartLocked = posState.isCartLocked,
                        isSubmittingOrder = posState.isSubmittingOrder,
                        onIncreaseQuantity = { item -> posViewModel.increaseCartItem(item) },
                        onDecreaseQuantity = handleDecrease,
                        quote = posState.quote,
                            isOffline = posState.isOffline,
                        quoteError = posState.quoteError?.asString(),
                        rupiahFormat = rupiahFormat,
                        onOpenDrawerKick = handleOpenDrawerKick,
                        onSendToKitchen = handleSendToKitchen,
                        onOpenCashModal = handleOpenCashModal,
                        onOpenQrisModal = handleOpenQrisModal,
                        onOpenEdcModal = handleOpenEdcModal,
                        failoverWarning = posState.failoverAlert?.asString(),
                        onReprintStations = { posViewModel.reprintStations() },
                        tables = posState.tables,
                        isLoadingTables = posState.isLoadingTables,
                        selectedTableId = posState.tableId,
                        onOpenTableBoard = { posViewModel.loadTables() },
                        onTableSelected = { posViewModel.selectTable(it) },
                        splitSection = splitSection,
                        onOpenSplitBill = handleOpenSplitBill,
                        onOpenOpenBills = { splitViewModel.showOpenBills() },
                        onNavigateToSettings = onNavigateToSettings,
                        onNavigateToCatalog = onNavigateToCatalog,
                        onNavigateToPairing = onNavigateToPairing,
                        onNavigateToKds = onNavigateToKds,
                        onNavigateToTables = onNavigateToTables,
                        onNavigateToTvQueue = onNavigateToTvQueue,
                        splitBillEnabled = splitBillEnabled,
                        canReopenClosedTab = posState.canReopenClosedTab,
                        hasLastSettledOrder = !posState.lastSettledOrderId.isNullOrBlank(),
                        lastSettledNeedsServe = posState.lastSettledNeedsServe,
                        onReopenClosedTab = { posViewModel.reopenClosedTab() },
                        onParkTab = { posViewModel.parkActiveTab() },
                        onServeLastOrder = { posViewModel.serveLastSettledOrder() },
                        onOpenDigitalReceipt = { showDigitalReceiptModal = true },
                        onOpenRefundOrder = { showRefundOrderModal = true },
                        onCloseTableSession = { posViewModel.closeFloorSession(it) },
                        onMoveTableSession = { s, t -> posViewModel.moveFloorSession(s, t) },
                        onMergeTableSession = { s, target -> posViewModel.mergeFloorSession(s, target) },
                        onSplitTableSession = { s, t -> posViewModel.splitFloorSession(s, t) },
                        onExtendTableSession = { s, mins -> posViewModel.extendFloorSession(s, mins) },
                        salesChannels = posState.salesChannels,
                        selectedSalesChannelId = posState.selectedSalesChannelId,
                        externalOrderRef = posState.externalOrderRef,
                        onSelectSalesChannel = { posViewModel.selectSalesChannel(it) },
                        onExternalOrderRefChanged = { posViewModel.updateExternalOrderRef(it) },
                        onSubmitPlatformPayment = handleSubmitPlatformPayment
                    )
                }
            }

            variantPickerProductId?.let { targetId ->
                posState.allProducts.firstOrNull { it.id == targetId }?.let { pickerProduct ->
                    PosVariantPickerDialog(
                        product = pickerProduct,
                        rupiahFormat = rupiahFormat,
                        onConfirm = { variant, notes ->
                            posViewModel.addProductToCart(pickerProduct, variant, notes)
                            variantPickerProductId = null
                        },
                        onDismiss = { variantPickerProductId = null }
                    )
                }
            }

            PosLandscapeModals(
                posState = posState,
                shiftState = shiftState,
                serviceState = serviceState,
                voidState = voidState,
                splitState = splitState,
                posViewModel = posViewModel,
                shiftViewModel = shiftViewModel,
                serviceRequestViewModel = serviceRequestViewModel,
                tabItemVoidViewModel = tabItemVoidViewModel,
                splitViewModel = splitViewModel,
                rupiahFormat = rupiahFormat,
                showDigitalReceiptModal = showDigitalReceiptModal,
                onDismissDigitalReceiptModal = { showDigitalReceiptModal = false },
                showRefundOrderModal = showRefundOrderModal,
                onDismissRefundOrderModal = { showRefundOrderModal = false }
            )
        }
    }
}

/** Request body for the server quote; order types follow the API (dine_in, takeaway). */
internal fun quoteRequestOf(
    cart: List<CartItem>,
    orderType: String,
    salesChannelId: String? = null
) = OrderQuoteRequest(
    orderType = if (salesChannelId != null || orderType != "DINE-IN") "takeaway" else "dine_in",
    salesChannelId = salesChannelId?.takeIf { it.isNotBlank() },
    items = cart.map {
        OrderQuoteItem(
            productId = it.product.id,
            variantId = it.variantId,
            quantity = it.quantity
        )
    }
)

@Composable
private fun PosVariantPickerDialog(
    product: CatalogProduct,
    rupiahFormat: NumberFormat,
    onConfirm: (com.azuredevid.cassy.data.model.CatalogVariant, String) -> Unit,
    onDismiss: () -> Unit
) {
    val availableVariants = remember(product.variants) { product.variants.filter { it.available } }
    val initialId = availableVariants.firstOrNull { it.isDefault }?.id ?: availableVariants.firstOrNull()?.id.orEmpty()
    var selectedVariantId by rememberSaveable(product.id) { mutableStateOf(initialId) }
    var itemNotes by rememberSaveable(product.id) { mutableStateOf("") }
    val selectedVariant = availableVariants.firstOrNull { it.id == selectedVariantId }

    com.azuredevid.cassy.ui.designsystem.CassyModalDialog(
        title = product.name,
        subtitle = androidx.compose.ui.res.stringResource(R.string.pos_variant_picker_subtitle),
        maxWidth = CassyDimens.ModalWidthNarrow,
        onDismissRequest = onDismiss,
        footer = {
            com.azuredevid.cassy.ui.designsystem.CassySecondaryButton(
                text = androidx.compose.ui.res.stringResource(R.string.btn_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            com.azuredevid.cassy.ui.designsystem.CassyPrimaryButton(
                text = androidx.compose.ui.res.stringResource(R.string.pos_variant_picker_add_btn),
                enabled = selectedVariant != null,
                onClick = { selectedVariant?.let { onConfirm(it, itemNotes) } },
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        availableVariants.forEach { variant ->
            val isSelected = variant.id == selectedVariantId
            com.azuredevid.cassy.ui.designsystem.CassyCard(
                onClick = { selectedVariantId = variant.id },
                borderColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                contentPadding = CassyDimens.SpaceMd
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        androidx.compose.material3.Text(
                            text = variant.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        )
                        if (variant.sku.isNotBlank()) {
                            androidx.compose.material3.Text(
                                text = "SKU ${variant.sku}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    androidx.compose.material3.Text(
                        text = androidx.compose.ui.res.stringResource(R.string.cash_chip_rp, rupiahFormat.format(variant.price)),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        com.azuredevid.cassy.ui.designsystem.CassyTextField(
            value = itemNotes,
            onValueChange = { itemNotes = it.take(120) },
            label = androidx.compose.ui.res.stringResource(R.string.pos_variant_picker_notes_label)
        )
    }
}
