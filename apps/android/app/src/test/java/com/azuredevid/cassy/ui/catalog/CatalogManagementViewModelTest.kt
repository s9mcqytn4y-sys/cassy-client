package com.azuredevid.cassy.ui.catalog

import androidx.datastore.core.DataStore
import com.azuredevid.cassy.core.security.DataStoreSessionManager
import com.azuredevid.cassy.data.model.CatalogCategory
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.CatalogSnapshot
import com.azuredevid.cassy.data.model.CatalogVariant
import com.azuredevid.cassy.data.model.ProductUpsertInput
import com.azuredevid.cassy.data.model.VariantUpsertInput
import com.azuredevid.cassy.domain.model.StaffIdentity
import com.azuredevid.cassy.domain.model.StoredSession
import com.azuredevid.cassy.domain.repository.CatalogRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogManagementViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class InMemorySessionDataStore(
        initial: StoredSession = StoredSession()
    ) : DataStore<StoredSession> {
        private val state = MutableStateFlow(initial)
        private val mutex = Mutex()
        override val data: Flow<StoredSession> = state
        override suspend fun updateData(transform: suspend (t: StoredSession) -> StoredSession): StoredSession =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }

    private class FakeCatalogRepository : CatalogRepository {
        var failAvailability = false
        var failVariant = false
        var createCategoryCalls = 0
        var createProductCalls = 0
        var updateProductCalls = 0
        var updateVariantCalls = 0
        var lastUpdatedVariantInput: VariantUpsertInput? = null

        val categories = mutableListOf(CatalogCategory("cat-1", "Kopi", 1, true))
        val products = mutableListOf(
            CatalogProduct(
                id = "prod-1",
                name = "Kopi Susu",
                categoryId = "cat-1",
                categoryName = "Kopi",
                description = "Gula aren",
                basePriceIdr = 25000L,
                imageUrl = "",
                prepStation = "bar",
                isAvailable = true,
                variants = listOf(
                    CatalogVariant(
                        id = "var-default",
                        name = "Reguler",
                        sku = "KOP-KOPI-REG",
                        price = 25000L,
                        isDefault = true,
                        available = true
                    )
                )
            )
        )

        override suspend fun getCatalog(storeSlug: String): Result<List<CatalogProduct>> = Result.success(products.toList())
        override suspend fun getStaffCatalog(): Result<CatalogSnapshot> =
            Result.success(CatalogSnapshot(categories.toList(), products.toList()))

        override suspend fun createCategory(name: String, displayOrder: Int, isActive: Boolean): Result<CatalogCategory> {
            createCategoryCalls++
            val created = CatalogCategory("cat-${categories.size + 1}", name, displayOrder, isActive)
            categories.add(created)
            return Result.success(created)
        }

        override suspend fun updateCategory(id: String, name: String, displayOrder: Int, isActive: Boolean): Result<CatalogCategory> =
            Result.failure(UnsupportedOperationException())

        override suspend fun deleteCategory(id: String): Result<Unit> = Result.success(Unit)

        override suspend fun createProduct(input: ProductUpsertInput): Result<CatalogProduct> {
            createProductCalls++
            val price = input.basePriceIdr ?: 0L
            val created = CatalogProduct(
                id = "prod-${products.size + 1}",
                name = input.name,
                categoryId = input.categoryId.orEmpty(),
                categoryName = categories.firstOrNull { it.id == input.categoryId }?.name.orEmpty(),
                description = input.description,
                basePriceIdr = price,
                imageUrl = "",
                prepStation = input.prepStation,
                isAvailable = input.isAvailable,
                productType = input.productType,
                variants = listOf(
                    CatalogVariant(
                        id = "var-${products.size + 1}",
                        name = input.defaultVariantName,
                        sku = input.defaultVariantSku,
                        price = price,
                        isDefault = true
                    )
                )
            )
            products.add(created)
            return Result.success(created)
        }

        override suspend fun updateProduct(id: String, input: ProductUpsertInput): Result<CatalogProduct> {
            updateProductCalls++
            val idx = products.indexOfFirst { it.id == id }
            if (idx < 0) return Result.failure(NoSuchElementException(id))
            val updated = products[idx].copy(
                name = input.name,
                categoryId = if (input.clearCategory) "" else input.categoryId.orEmpty(),
                description = input.description,
                productType = input.productType,
                prepStation = input.prepStation,
                isAvailable = input.isAvailable
            )
            products[idx] = updated
            return Result.success(updated)
        }

        override suspend fun archiveProduct(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun setProductAvailability(id: String, isAvailable: Boolean): Result<Unit> =
            if (failAvailability) Result.failure(IllegalStateException("Network error"))
            else Result.success(Unit)

        override suspend fun createVariant(productId: String, input: VariantUpsertInput): Result<CatalogVariant> =
            if (failVariant) Result.failure(IllegalStateException("Save variant failed"))
            else Result.success(CatalogVariant(id = "var-1", name = input.name, sku = input.sku, price = input.price, isDefault = input.isDefault))

        override suspend fun updateVariant(variantId: String, input: VariantUpsertInput): Result<CatalogVariant> {
            if (failVariant) return Result.failure(IllegalStateException("Update variant failed"))
            updateVariantCalls++
            lastUpdatedVariantInput = input
            val updatedVariant = CatalogVariant(
                id = variantId,
                name = input.name,
                sku = input.sku,
                price = input.price,
                isDefault = input.isDefault,
                available = input.isAvailable
            )
            val prodIdx = products.indexOfFirst { p -> p.variants.any { it.id == variantId } }
            if (prodIdx >= 0) {
                val p = products[prodIdx]
                products[prodIdx] = p.copy(
                    basePriceIdr = if (input.isDefault) input.price else p.basePriceIdr,
                    variants = p.variants.map { if (it.id == variantId) updatedVariant else it }
                )
            }
            return Result.success(updatedVariant)
        }

        override suspend fun archiveVariant(variantId: String): Result<Unit> = Result.success(Unit)
        override suspend fun uploadProductImage(productId: String, webpBytes: ByteArray): Result<String> =
            Result.success("https://cdn.example.com/p.jpg")
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun cashierRole_cannotManageCatalogCrud_butCanToggleAvailabilityWithRollbackOnError() = runTest {
        val sessionManager = DataStoreSessionManager(InMemorySessionDataStore(), backgroundScope)
        sessionManager.saveLoginSession(
            accessToken = "jwt-cashier",
            accessTokenExpiresAt = "2026-11-14T00:00:00Z",
            sessionExpiresAt = "2026-11-15T00:00:00Z",
            staff = StaffIdentity("u1", "Kasir", "kasir@cassy.id", "cashier", "s1", "kopi", "Kopi")
        )
        val repo = FakeCatalogRepository()
        val vm = CatalogManagementViewModel(repo, sessionManager, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(vm.uiState.value.canManageCatalog)
        vm.saveCategory(null, "Pastry", 2, true)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, repo.createCategoryCalls)

        // Optimistic toggle succeeds when server accepts
        vm.toggleProductAvailability(vm.uiState.value.products.single())
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.products.single().isAvailable)

        // Optimistic toggle rolls back when server fails
        repo.failAvailability = true
        vm.toggleProductAvailability(vm.uiState.value.products.single())
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.products.single().isAvailable)
    }

    @Test
    fun ownerRole_canManageCatalogAndCreateCategory() = runTest {
        val sessionManager = DataStoreSessionManager(InMemorySessionDataStore(), backgroundScope)
        sessionManager.saveLoginSession(
            accessToken = "jwt-owner",
            accessTokenExpiresAt = "2026-11-14T00:00:00Z",
            sessionExpiresAt = "2026-11-15T00:00:00Z",
            staff = StaffIdentity("u2", "Owner", "owner@cassy.id", "owner", "s1", "kopi", "Kopi")
        )
        val repo = FakeCatalogRepository()
        val vm = CatalogManagementViewModel(repo, sessionManager, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.canManageCatalog)
        vm.saveCategory(null, "Pastry", 2, true)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, repo.createCategoryCalls)
        assertEquals(2, vm.uiState.value.categories.size)
    }

    @Test
    fun saveVariant_emitsVariantSavedOnlyOnSuccess() = runTest {
        val sessionManager = DataStoreSessionManager(InMemorySessionDataStore(), backgroundScope)
        sessionManager.saveLoginSession(
            accessToken = "jwt-owner",
            accessTokenExpiresAt = "2026-11-14T00:00:00Z",
            sessionExpiresAt = "2026-11-15T00:00:00Z",
            staff = StaffIdentity("u2", "Owner", "owner@cassy.id", "owner", "s1", "kopi", "Kopi")
        )
        val repo = FakeCatalogRepository()
        val vm = CatalogManagementViewModel(repo, sessionManager, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        val effects = mutableListOf<CatalogManagementUiEffect>()
        val collectJob = backgroundScope.launch {
            vm.effects.take(3).toList(effects)
        }

        repo.failVariant = true
        vm.saveVariant("prod-1", null, VariantUpsertInput(name = "Large", price = 30000L, isDefault = false))
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(effects.any { it is CatalogManagementUiEffect.VariantSaved })

        repo.failVariant = false
        vm.saveVariant("prod-1", null, VariantUpsertInput(name = "Large", price = 30000L, isDefault = false))
        testDispatcher.scheduler.advanceUntilIdle()
        collectJob.join()
        assertTrue(effects.any { it is CatalogManagementUiEffect.VariantSaved })
    }

    @Test
    fun skuFormatter_sanitizesSuggestsAndCapsPriceDigits() {
        assertEquals("KOP-AMER_01.REG", SkuFormatter.sanitize(" kop-amer_01.reg!@# "))
        assertTrue(SkuFormatter.isValid(""))
        assertTrue(SkuFormatter.isValid("KOP-AMER-REG"))
        assertFalse(SkuFormatter.isValid("kopi spasi"))
        assertEquals("KOP-AMER-REG", SkuFormatter.suggest("Kopi", "Americano", "Reguler"))
        assertEquals("KOP-ES-KOPI-LAR", SkuFormatter.suggest("Kopi", "Es Kopi Susu", "Large"))
        assertEquals("25000", SkuFormatter.sanitizePriceDigits("Rp 0025.000"))
        assertEquals("0", SkuFormatter.sanitizePriceDigits("0"))
    }

    @Test
    fun searchQuery_matchesVariantSkuCaseInsensitive() = runTest {
        val sessionManager = DataStoreSessionManager(InMemorySessionDataStore(), backgroundScope)
        sessionManager.saveLoginSession(
            accessToken = "jwt-owner",
            accessTokenExpiresAt = "2026-11-14T00:00:00Z",
            sessionExpiresAt = "2026-11-15T00:00:00Z",
            staff = StaffIdentity("u2", "Owner", "owner@cassy.id", "owner", "s1", "kopi", "Kopi")
        )
        val repo = FakeCatalogRepository()
        val vm = CatalogManagementViewModel(repo, sessionManager, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.updateSearchQuery("kop-kopi-reg")
        assertEquals(1, vm.uiState.value.displayedProducts.size)

        vm.updateSearchQuery("SKU-TIDAK-ADA")
        assertTrue(vm.uiState.value.displayedProducts.isEmpty())
    }

    @Test
    fun saveProduct_editSyncsDefaultVariantPriceAndPreservesSku_andRejectsOverflowPrice() = runTest {
        val sessionManager = DataStoreSessionManager(InMemorySessionDataStore(), backgroundScope)
        sessionManager.saveLoginSession(
            accessToken = "jwt-owner",
            accessTokenExpiresAt = "2026-11-14T00:00:00Z",
            sessionExpiresAt = "2026-11-15T00:00:00Z",
            staff = StaffIdentity("u2", "Owner", "owner@cassy.id", "owner", "s1", "kopi", "Kopi")
        )
        val repo = FakeCatalogRepository()
        val vm = CatalogManagementViewModel(repo, sessionManager, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        // Price > 100_000_000L must fail fast without calling repository
        vm.saveProduct(
            editingId = "prod-1",
            input = ProductUpsertInput(
                categoryId = "cat-1",
                name = "Kopi Susu",
                description = "Gula aren",
                productType = "prepared",
                prepStation = "bar",
                basePriceIdr = 250_000_000L,
                defaultVariantSku = "KOP-KOPI-REG"
            )
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, repo.updateProductCalls)
        assertEquals(0, repo.updateVariantCalls)

        // Valid 1-step edit updates product metadata AND syncs default variant price + SKU
        vm.saveProduct(
            editingId = "prod-1",
            input = ProductUpsertInput(
                categoryId = "cat-1",
                name = "Kopi Susu Spesial",
                description = "Gula aren organik",
                productType = "prepared",
                prepStation = "bar",
                basePriceIdr = 28_000L,
                defaultVariantSku = "kop-spes-reg"
            )
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, repo.updateProductCalls)
        assertEquals(1, repo.updateVariantCalls)
        assertEquals(28_000L, repo.lastUpdatedVariantInput?.price)
        assertEquals("KOP-SPES-REG", repo.lastUpdatedVariantInput?.sku)
        assertEquals("Kopi Susu Spesial", vm.uiState.value.products.single().name)
        assertEquals(28_000L, vm.uiState.value.products.single().basePriceIdr)
    }
}
