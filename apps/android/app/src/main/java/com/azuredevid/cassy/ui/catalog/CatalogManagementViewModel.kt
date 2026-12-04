package com.azuredevid.cassy.ui.catalog

import com.azuredevid.cassy.ui.designsystem.toUiText
import com.azuredevid.cassy.ui.designsystem.UiText
import com.azuredevid.cassy.R
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.azuredevid.cassy.core.security.SessionManager
import com.azuredevid.cassy.core.util.ImageCompressor
import com.azuredevid.cassy.data.model.CatalogCategory
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.ProductUpsertInput
import com.azuredevid.cassy.data.model.VariantUpsertInput
import com.azuredevid.cassy.domain.repository.CatalogRepository
import com.azuredevid.cassy.ui.designsystem.CassyToastTone
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class CatalogManagementUiState(
    val categories: List<CatalogCategory> = emptyList(),
    val products: List<CatalogProduct> = emptyList(),
    val selectedCategoryId: String = "all",
    val searchQuery: String = "",
    val canManageCatalog: Boolean = false,
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val isUploadingImage: Boolean = false,
    val errorMessage: UiText? = null
) {
    val displayedProducts: List<CatalogProduct>
        get() {
            val filteredByCategory = if (selectedCategoryId == "all") {
                products
            } else {
                products.filter { it.categoryId == selectedCategoryId }
            }
            if (searchQuery.isBlank()) return filteredByCategory
            return filteredByCategory.filter { product ->
                product.name.contains(searchQuery, ignoreCase = true) ||
                    product.description.contains(searchQuery, ignoreCase = true) ||
                    product.variants.any { it.sku.contains(searchQuery, ignoreCase = true) }
            }
        }
}

sealed interface CatalogManagementUiEffect {
    data class ShowMessage(
        val message: UiText,
        val tone: CassyToastTone = CassyToastTone.INFO
    ) : CatalogManagementUiEffect
    data object ProductSaved : CatalogManagementUiEffect
    data object VariantSaved : CatalogManagementUiEffect
}

class CatalogManagementViewModel(
    private val catalogRepository: CatalogRepository,
    private val sessionManager: SessionManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CatalogManagementUiState(
            selectedCategoryId = savedStateHandle.get<String>(KEY_SELECTED_CAT) ?: "all",
            searchQuery = savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty()
        )
    )
    val uiState: StateFlow<CatalogManagementUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<CatalogManagementUiEffect>()
    val effects: SharedFlow<CatalogManagementUiEffect> = _effects.asSharedFlow()

    init {
        refreshCatalog()
    }

    fun refreshCatalog() {
        viewModelScope.launch {
            val session = sessionManager.currentSession()
            if (session == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        canManageCatalog = false,
                        errorMessage = UiText.res(R.string.msg_staff_session_inactive)
                    )
                }
                return@launch
            }
            val role = session.staff?.role?.lowercase().orEmpty()
            val canManage = role == "owner" || role == "manager"

            _uiState.update { it.copy(isLoading = true, canManageCatalog = canManage, errorMessage = null) }
            catalogRepository.getStaffCatalog().fold(
                onSuccess = { snapshot ->
                    _uiState.update {
                        it.copy(
                            categories = snapshot.categories,
                            products = snapshot.products,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.toUiText(R.string.msg_catalog_load_failed)
                        )
                    }
                }
            )
        }
    }

    fun selectCategory(categoryId: String) {
        savedStateHandle[KEY_SELECTED_CAT] = categoryId
        _uiState.update { it.copy(selectedCategoryId = categoryId) }
    }

    fun updateSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleProductAvailability(product: CatalogProduct) {
        val nextValue = !product.isAvailable
        _uiState.update { state ->
            state.copy(
                products = state.products.map {
                    if (it.id == product.id) it.copy(isAvailable = nextValue) else it
                }
            )
        }
        viewModelScope.launch {
            catalogRepository.setProductAvailability(product.id, nextValue).onFailure { err ->
                // Rollback optimistic toggle on server rejection/network failure.
                _uiState.update { state ->
                    state.copy(
                        products = state.products.map {
                            if (it.id == product.id) it.copy(isAvailable = product.isAvailable) else it
                        }
                    )
                }
                _effects.emit(
                    CatalogManagementUiEffect.ShowMessage(
                        err.toUiText(R.string.catalog_msg_availability_failed)
                    )
                )
            }
        }
    }

    fun saveCategory(
        editingId: String?,
        name: String,
        displayOrder: Int,
        isActive: Boolean
    ) {
        if (!_uiState.value.canManageCatalog) return
        val trimmed = name.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_category_name_required)))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            val res = if (editingId.isNullOrBlank()) {
                catalogRepository.createCategory(trimmed, displayOrder, isActive)
            } else {
                catalogRepository.updateCategory(editingId, trimmed, displayOrder, isActive)
            }
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_category_saved)))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_category_save_failed)))
                }
            )
        }
    }

    fun deleteCategory(categoryId: String) {
        if (!_uiState.value.canManageCatalog) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            catalogRepository.deleteCategory(categoryId).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            selectedCategoryId = if (it.selectedCategoryId == categoryId) "all" else it.selectedCategoryId
                        )
                    }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_category_deleted)))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_category_delete_failed)))
                }
            )
        }
    }

    fun saveProduct(editingId: String?, input: ProductUpsertInput) {
        if (!_uiState.value.canManageCatalog || _uiState.value.isSubmitting) return
        if (input.name.isBlank()) {
            viewModelScope.launch {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_product_name_required)))
            }
            return
        }
        val sanitizedSku = SkuFormatter.sanitize(input.defaultVariantSku)
        if (!SkuFormatter.isValid(sanitizedSku)) {
            viewModelScope.launch {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_sku_invalid), CassyToastTone.ERROR))
            }
            return
        }
        val price = input.basePriceIdr
        if (editingId.isNullOrBlank() && (price == null || price < 0L)) {
            viewModelScope.launch {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_product_price_required)))
            }
            return
        }
        if (price != null && (price < 0L || price > SkuFormatter.MAX_ITEM_PRICE_IDR)) {
            viewModelScope.launch {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_price_out_of_range), CassyToastTone.ERROR))
            }
            return
        }

        val normalizedInput = input.copy(defaultVariantSku = sanitizedSku)
        val existingProduct = editingId?.let { id -> _uiState.value.products.find { it.id == id } }
        val defaultVariant = existingProduct?.variants?.firstOrNull { it.isDefault } ?: existingProduct?.variants?.firstOrNull()

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            val res = if (editingId.isNullOrBlank()) {
                catalogRepository.createProduct(normalizedInput)
            } else {
                catalogRepository.updateProduct(editingId, normalizedInput)
            }
            res.fold(
                onSuccess = {
                    if (!editingId.isNullOrBlank() && defaultVariant != null) {
                        val nextPrice = price ?: defaultVariant.price
                        val priceChanged = nextPrice != defaultVariant.price
                        val skuChanged = sanitizedSku != defaultVariant.sku
                        if (priceChanged || skuChanged) {
                            val variantRes = catalogRepository.updateVariant(
                                defaultVariant.id,
                                VariantUpsertInput(
                                    name = defaultVariant.name,
                                    sku = sanitizedSku,
                                    price = nextPrice,
                                    isDefault = defaultVariant.isDefault,
                                    isAvailable = defaultVariant.available
                                )
                            )
                            if (variantRes.isFailure) {
                                _uiState.update { it.copy(isSubmitting = false) }
                                val err = variantRes.exceptionOrNull()
                                _effects.emit(
                                    CatalogManagementUiEffect.ShowMessage(
                                        err?.toUiText(R.string.catalog_msg_variant_save_failed)
                                            ?: UiText.res(R.string.catalog_msg_variant_save_failed),
                                        CassyToastTone.ERROR
                                    )
                                )
                                refreshCatalog()
                                return@fold
                            }
                        }
                    }
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ProductSaved)
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_product_saved), CassyToastTone.SUCCESS))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_product_save_failed), CassyToastTone.ERROR))
                }
            )
        }
    }

    fun archiveProduct(productId: String) {
        if (!_uiState.value.canManageCatalog) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            catalogRepository.archiveProduct(productId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_product_archived)))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_product_archive_failed)))
                }
            )
        }
    }

    fun saveVariant(productId: String, editingVariantId: String?, input: VariantUpsertInput) {
        if (!_uiState.value.canManageCatalog || _uiState.value.isSubmitting) return
        val sanitizedSku = SkuFormatter.sanitize(input.sku)
        if (input.name.isBlank() || input.price < 0L || input.price > SkuFormatter.MAX_ITEM_PRICE_IDR || !SkuFormatter.isValid(sanitizedSku)) {
            viewModelScope.launch {
                val errRes = if (input.price > SkuFormatter.MAX_ITEM_PRICE_IDR) {
                    R.string.catalog_msg_price_out_of_range
                } else if (!SkuFormatter.isValid(sanitizedSku)) {
                    R.string.catalog_msg_sku_invalid
                } else {
                    R.string.catalog_msg_variant_invalid
                }
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(errRes), CassyToastTone.ERROR))
            }
            return
        }
        val normalizedInput = input.copy(sku = sanitizedSku)
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            val res = if (editingVariantId.isNullOrBlank()) {
                catalogRepository.createVariant(productId, normalizedInput)
            } else {
                catalogRepository.updateVariant(editingVariantId, normalizedInput)
            }
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.VariantSaved)
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_variant_saved)))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_variant_save_failed)))
                }
            )
        }
    }

    fun archiveVariant(variantId: String) {
        if (!_uiState.value.canManageCatalog) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            catalogRepository.archiveVariant(variantId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_variant_archived)))
                    refreshCatalog()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_variant_archive_failed)))
                }
            )
        }
    }

    fun uploadProductImage(productId: String, readBytes: () -> ByteArray?) {
        if (!_uiState.value.canManageCatalog || _uiState.value.isUploadingImage) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploadingImage = true) }
            val rawBytes = withContext(ioDispatcher) { runCatching(readBytes).getOrNull() }
            if (rawBytes == null || rawBytes.isEmpty()) {
                _uiState.update { it.copy(isUploadingImage = false) }
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_image_read_failed)))
                return@launch
            }
            if (rawBytes.size > MAX_RAW_IMAGE_BYTES) {
                _uiState.update { it.copy(isUploadingImage = false) }
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_image_too_large)))
                return@launch
            }
            uploadCompressedBytes(productId, rawBytes)
        }
    }

    fun uploadProductImage(productId: String, rawImageBytes: ByteArray) {
        if (!_uiState.value.canManageCatalog || _uiState.value.isUploadingImage) return
        viewModelScope.launch {
            if (rawImageBytes.isEmpty()) {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_image_read_failed)))
                return@launch
            }
            if (rawImageBytes.size > MAX_RAW_IMAGE_BYTES) {
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_image_too_large)))
                return@launch
            }
            _uiState.update { it.copy(isUploadingImage = true) }
            uploadCompressedBytes(productId, rawImageBytes)
        }
    }

    private suspend fun uploadCompressedBytes(productId: String, rawImageBytes: ByteArray) {
        val webpBytes = withContext(ioDispatcher) {
            ImageCompressor.compressBytes(rawImageBytes)
        }
        catalogRepository.uploadProductImage(productId, webpBytes).fold(
            onSuccess = { imageUrl ->
                _uiState.update { state ->
                    state.copy(
                        isUploadingImage = false,
                        products = state.products.map {
                            if (it.id == productId) it.copy(imageUrl = imageUrl) else it
                        }
                    )
                }
                _effects.emit(CatalogManagementUiEffect.ShowMessage(UiText.res(R.string.catalog_msg_photo_uploaded)))
            },
            onFailure = { err ->
                _uiState.update { it.copy(isUploadingImage = false) }
                _effects.emit(CatalogManagementUiEffect.ShowMessage(err.toUiText(R.string.catalog_msg_photo_upload_failed)))
            }
        )
    }

    private companion object {
        private const val KEY_SELECTED_CAT = "catalog_selected_category_id"
        private const val KEY_SEARCH_QUERY = "catalog_search_query"
        private const val MAX_RAW_IMAGE_BYTES = 10 * 1024 * 1024
    }
}
