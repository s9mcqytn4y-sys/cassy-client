package com.azuredevid.cassy.ui.pos

import com.azuredevid.cassy.core.security.SessionManager
import com.azuredevid.cassy.data.local.OfflineOrderDao
import com.azuredevid.cassy.data.local.OfflineOrderItemPayload
import com.azuredevid.cassy.data.local.OfflinePendingOrderEntity
import com.azuredevid.cassy.data.local.OfflineSyncCoordinator
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.CatalogVariant
import com.azuredevid.cassy.data.network.CassyHttpClientFactory
import com.azuredevid.cassy.data.network.StaffIdentityDto
import com.azuredevid.cassy.data.repository.ServerSettingsRepository
import com.azuredevid.cassy.domain.model.CreatePosOrderInput
import com.azuredevid.cassy.domain.model.InitiatePosPaymentInput
import com.azuredevid.cassy.domain.model.InitiatePosPaymentResult
import com.azuredevid.cassy.domain.model.OfflinePinVerifier
import com.azuredevid.cassy.domain.model.PosOrder
import com.azuredevid.cassy.domain.model.PosOrderDetail
import com.azuredevid.cassy.domain.model.PosPaymentAttempt
import com.azuredevid.cassy.domain.model.StaffIdentity
import com.azuredevid.cassy.domain.model.StoredCookie
import com.azuredevid.cassy.domain.model.StoredSession
import com.azuredevid.cassy.domain.repository.PosOrderRepository
import com.azuredevid.cassy.domain.repository.DeviceOfflineOrderSyncItem
import com.azuredevid.cassy.domain.repository.DeviceOfflineOrderSyncOutcome
import com.azuredevid.cassy.domain.repository.PublicQueueEntry
import com.azuredevid.cassy.domain.repository.PublicQueueRepository
import com.azuredevid.cassy.domain.repository.PublicQueueSnapshot
import com.azuredevid.cassy.ui.queue.TvQueueDisplayViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class Phase2And3IntegrityTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `StaffIdentityDto decodes backend id field and falls back to legacy user_id`() {
        val fromId = CassyHttpClientFactory.defaultJson.decodeFromString(
            StaffIdentityDto.serializer(),
            """{"id":"usr-99","full_name":"Rina","role":"manager"}"""
        )
        assertEquals("usr-99", fromId.toDomain().userId)

        val fromLegacy = CassyHttpClientFactory.defaultJson.decodeFromString(
            StaffIdentityDto.serializer(),
            """{"user_id":"usr-legacy","full_name":"Budi","role":"cashier"}"""
        )
        assertEquals("usr-legacy", fromLegacy.toDomain().userId)
    }

    @Test
    fun `CassyHttpClientFactory keeps staff session on offline IOException and clears on 401`() = runTest {
        val fakeSession = FakeMemorySessionManager(
            StoredSession(
                accessToken = "expired-at",
                staff = StaffIdentity(userId = "u1", fullName = "Ayu", email = "a@b.id", role = "cashier", storeId = "s1", storeSlug = "kopi-1", storeName = "Kopi 1")
            )
        )
        val settings = FakeMemoryServerSettings("https://api.cassy.test")

        var failRefreshWithNetworkDrop = true
        val engine = MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/refresh") -> {
                    if (failRefreshWithNetworkDrop) {
                        throw IOException("Wi-Fi disconnected")
                    } else {
                        respond(
                            content = """{"error":"session expired"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, "application/json")
                        )
                    }
                }
                else -> respond(
                    content = """{"error":"expired"}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json")
                )
            }
        }

        val clientOffline = CassyHttpClientFactory.create(fakeSession, settings, engine)

        // 1. Network drop during refresh MUST NOT wipe the staff session!
        runCatching { clientOffline.get("https://api.cassy.test/api/v1/pos/tables") }
        assertNotNull("Session must survive transient offline refresh failure", fakeSession.currentSession())

        // 2. Explicit 401 from refresh endpoint MUST clear the staff session.
        failRefreshWithNetworkDrop = false
        val clientUnauthorized = CassyHttpClientFactory.create(fakeSession, settings, engine)
        runCatching { clientUnauthorized.get("https://api.cassy.test/api/v1/pos/tables") }
        assertNull("Session must clear when server explicitly rejects refresh with 401", fakeSession.currentSession())
    }

    @Test
    fun `OfflineSyncCoordinator isolates pending sync per active storeSlug`() = runTest {
        val dao = StoreScopedFakeDao()
        val syncedOrderSlugs = mutableListOf<String>()
        val repo = object : PosOrderRepository {
            override suspend fun syncDeviceOfflineOrders(items: List<DeviceOfflineOrderSyncItem>): Result<List<DeviceOfflineOrderSyncOutcome>> {
                syncedOrderSlugs.addAll(items.map { it.customerName })
                return Result.success(items.map { DeviceOfflineOrderSyncOutcome(it.clientOrderId, "accepted") })
            }
            override suspend fun createOrder(input: CreatePosOrderInput): Result<PosOrder> {
                syncedOrderSlugs.add(input.customerName)
                return Result.success(PosOrder(id = "ord-${input.idempotencyKey}", orderNumber = "ORD-1", totalAmount = 25_000L))
            }
            override suspend fun initiatePayment(input: InitiatePosPaymentInput): Result<InitiatePosPaymentResult> =
                Result.success(InitiatePosPaymentResult(payment = PosPaymentAttempt("p1", "pr1", "cash", "paid", 25_000L)))
            override suspend fun getOrder(orderId: String): Result<PosOrderDetail> =
                Result.failure(UnsupportedOperationException())
        }

        var activeSlug: String? = "store-alpha"
        val coordinator = OfflineSyncCoordinator(
            offlineOrderDao = dao,
            posOrderRepository = repo,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            activeStoreSlugProvider = { activeSlug }
        )

        coordinator.enqueueCashOrder("store-alpha", "takeaway", null, "Guest-Alpha", listOf(OfflineOrderItemPayload("p1", 1)), 30_000L,
            cashierId = "cashier-alpha", shiftId = "shift-alpha", catalogVersion = "catalog-alpha", offlineQueueNumber = "ALPHA-1")
        coordinator.enqueueCashOrder("store-beta", "takeaway", null, "Guest-Beta", listOf(OfflineOrderItemPayload("p2", 1)), 30_000L,
            cashierId = "cashier-beta", shiftId = "shift-beta", catalogVersion = "catalog-beta", offlineQueueNumber = "BETA-1")

        val countAlpha = coordinator.syncPendingOrders()
        assertEquals(1, countAlpha)
        assertEquals(listOf("Guest-Alpha"), syncedOrderSlugs)
        assertEquals(1, dao.countPendingForStore("store-beta"))
    }

    @Test
    fun `PosUiState displayedProducts matches variant SKU and TvQueueDisplayViewModel includes queued orders`() = runTest(testDispatcher) {
        val prod = CatalogProduct(
            id = "p-kopi",
            name = "Es Kopi Susu",
            categoryId = "cat-1",
            categoryName = "Kopi",
            description = "Kopi gula aren",
            basePriceIdr = 22_000L,
            imageUrl = "",
            prepStation = "bar",
            variants = listOf(CatalogVariant(id = "v1", name = "Large", sku = "KOP-SUSU-LRG", price = 26_000L))
        )
        val state = PosUiState(allProducts = listOf(prod), searchQuery = "KOP-SUSU-LRG")
        assertEquals(1, state.displayedProducts.size)

        val fakeSettings = FakeMemoryServerSettings("https://api.cassy.test")
        val queueRepo = object : PublicQueueRepository {
            override suspend fun fetchQueue(displayToken: String): Result<PublicQueueSnapshot> =
                Result.success(
                    PublicQueueSnapshot(
                        storeName = "Kopi Nusantara",
                        storeTimezone = "Asia/Jakarta",
                        orders = listOf(
                            PublicQueueEntry("A01", "queued"),
                            PublicQueueEntry("A02", "preparing"),
                            PublicQueueEntry("A03", "ready")
                        )
                    )
                )

            override suspend fun requestWsTicket(displayToken: String): Result<String> =
                Result.success("ws-ticket-1")
        }
        val vm = TvQueueDisplayViewModel(queueRepo, pollIntervalMs = 60_000L, serverSettings = fakeSettings)
        vm.setTokenInput("tv-tok-1")
        vm.pairAndStart()
        testDispatcher.scheduler.runCurrent()
        assertEquals(listOf("A01", "A02"), vm.uiState.value.preparingNumbers)
        assertEquals(listOf("A03"), vm.uiState.value.readyNumbers)
        assertEquals("tv-tok-1", fakeSettings.getTvDisplayToken())
        vm.disconnect()
    }

    private class FakeMemoryServerSettings(private var url: String) : ServerSettingsRepository {
        private var tvToken: String? = null
        override fun getBaseUrl(): String = url
        override fun setBaseUrl(url: String) { this.url = url }
        override fun getTvDisplayToken(): String? = tvToken
        override fun setTvDisplayToken(token: String?) { tvToken = token }
    }

    private class FakeMemorySessionManager(initial: StoredSession?) : SessionManager {
        private val flow = MutableStateFlow(initial)
        override val sessionFlow: StateFlow<StoredSession?> = flow
        override fun currentSession(): StoredSession? = flow.value
        override fun getAccessToken(): String? = flow.value?.accessToken
        override fun getStoreSlug(): String? = flow.value?.staff?.storeSlug
        override fun getDeviceCredential(): String? = flow.value?.deviceCredential
        override suspend fun awaitLoaded(): StoredSession? = flow.value
        override suspend fun saveLoginSession(
            accessToken: String, accessTokenExpiresAt: String, sessionExpiresAt: String,
            staff: StaffIdentity, permissions: List<String>, pinChangeRequired: Boolean,
            deviceCredential: String?, offlinePinVerifier: OfflinePinVerifier?
        ) {
            flow.value = StoredSession(accessToken, accessTokenExpiresAt, sessionExpiresAt, staff, permissions, pinChangeRequired, deviceCredential, offlinePinVerifier)
        }
        override suspend fun updateRefreshedTokens(
            accessToken: String, accessTokenExpiresAt: String, sessionExpiresAt: String,
            staff: StaffIdentity?, permissions: List<String>?
        ) {
            flow.value = flow.value?.copy(accessToken = accessToken, staff = staff ?: flow.value?.staff)
        }
        override suspend fun saveCookies(cookies: List<StoredCookie>) {}
        override suspend fun getCookies(): List<StoredCookie> = emptyList()
        override suspend fun clearSession(preserveDeviceBinding: Boolean) { flow.value = null }
    }

    private class StoreScopedFakeDao : OfflineOrderDao {
        private val rows = linkedMapOf<String, OfflinePendingOrderEntity>()
        private val f = MutableStateFlow(0)
        override suspend fun getPendingOrders(): List<OfflinePendingOrderEntity> =
            rows.values.filter { it.syncStatus == OfflinePendingOrderEntity.STATUS_PENDING }
        override suspend fun getPendingOrdersForStore(storeSlug: String): List<OfflinePendingOrderEntity> =
            rows.values.filter { it.storeSlug == storeSlug && it.syncStatus == OfflinePendingOrderEntity.STATUS_PENDING }
        override fun observePendingCount(): Flow<Int> = f.map { getPendingOrders().size }
        override fun observePendingCountForStore(storeSlug: String): Flow<Int> = f.map { getPendingOrdersForStore(storeSlug).size }
        override suspend fun countPending(): Int = getPendingOrders().size
        override suspend fun countPendingForStore(storeSlug: String): Int = getPendingOrdersForStore(storeSlug).size
        override suspend fun upsert(order: OfflinePendingOrderEntity) { rows[order.clientOrderId] = order; f.value = rows.size }
        override suspend fun updateStatus(clientOrderId: String, status: String, error: String) {
            rows[clientOrderId]?.let { rows[clientOrderId] = it.copy(syncStatus = status, lastError = error) }
        }
        override suspend fun pruneSynced(olderThanMs: Long) {}
        override suspend fun deleteByStore(storeSlug: String) { rows.entries.removeIf { it.value.storeSlug == storeSlug } }
    }
}
