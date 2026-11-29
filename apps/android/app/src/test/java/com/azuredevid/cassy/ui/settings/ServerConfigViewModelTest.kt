package com.azuredevid.cassy.ui.settings

import androidx.lifecycle.SavedStateHandle
import com.azuredevid.cassy.data.repository.ServerSettingsRepository
import com.azuredevid.cassy.domain.repository.DiscoveredLocalServer
import com.azuredevid.cassy.domain.repository.LocalServerDiscoveryRepository
import com.azuredevid.cassy.domain.repository.ServerConnectionStatus
import com.azuredevid.cassy.domain.repository.ServerConnectivityState
import com.azuredevid.cassy.domain.repository.ServerHealthMonitor
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerConfigViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeServerSettingsRepository(
        private var currentUrl: String = "http://10.0.2.2:8080"
    ) : ServerSettingsRepository {
        override fun getBaseUrl(): String = currentUrl
        override fun setBaseUrl(url: String) {
            currentUrl = url.trim().trimEnd('/')
        }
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
    fun savedStateHandleRestoresEditedUrlAcrossRecreation() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("http://10.0.2.2:8080")
        val handle = SavedStateHandle()
        val firstVm = ServerConfigViewModel(repo, savedStateHandle = handle)
        firstVm.applyPreset("https://api.abbdullaziz.online")

        val recreatedVm = ServerConfigViewModel(repo, savedStateHandle = handle)
        assertEquals("https://api.abbdullaziz.online", recreatedVm.uiState.value.urlInput)
    }

    @Test
    fun save_validatesSchemeAndPersistsNormalizedUrl() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository()
        val vm = ServerConfigViewModel(repo)

        vm.onUrlChanged("ftp://invalid")
        assertFalse(vm.save())
        assertTrue(vm.uiState.value.isUrlInvalid)

        vm.onUrlChanged("https://api.abbdullaziz.online/")
        assertTrue(vm.save())
        assertFalse(vm.uiState.value.isUrlInvalid)
        assertTrue(vm.uiState.value.isSaved)
        assertEquals("https://api.abbdullaziz.online", repo.getBaseUrl())
    }

    @Test
    fun testConnection_successAndFailureProbeHealthEndpoint() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        var requestedPath = ""
        val okClient = HttpClient(
            MockEngine(
                MockEngineConfig().apply {
                    dispatcher = testDispatcher
                    addHandler { request ->
                        requestedPath = request.url.encodedPath
                        respond(
                            content = """{"status":"ok"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json")
                        )
                    }
                }
            )
        )

        val okEffects = mutableListOf<ServerConfigUiEffect>()
        val okVm = ServerConfigViewModel(repo, httpClient = okClient)
        val okJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            okVm.effects.collect { okEffects += it }
        }
        okVm.testConnection()
        advanceUntilIdle()
        okJob.cancel()
        okClient.close()

        assertEquals("/api/v1/health", requestedPath)
        assertEquals(true, okVm.uiState.value.probeStatusOk)
        assertEquals(200, okVm.uiState.value.probeHttpCode)
        assertNotNull(okVm.uiState.value.probeLatencyMs)
        assertTrue((okEffects.singleOrNull() as? ServerConfigUiEffect.ShowProbeResult)?.success == true)

        val failClient = HttpClient(
            MockEngine(
                MockEngineConfig().apply {
                    dispatcher = testDispatcher
                    addHandler {
                        respond(
                            content = "unavailable",
                            status = HttpStatusCode.ServiceUnavailable
                        )
                    }
                }
            )
        )
        val failEffects = mutableListOf<ServerConfigUiEffect>()
        val failVm = ServerConfigViewModel(repo, httpClient = failClient)
        val failJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            failVm.effects.collect { failEffects += it }
        }
        failVm.testConnection()
        advanceUntilIdle()
        failJob.cancel()
        failClient.close()

        assertEquals(false, failVm.uiState.value.probeStatusOk)
        assertEquals(503, failVm.uiState.value.probeHttpCode)
        assertTrue((failEffects.singleOrNull() as? ServerConfigUiEffect.ShowProbeResult)?.success == false)
    }

    @Test
    fun strictUrlValidation_cleartextHint_andSaveRequestsHealthProbe() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository()
        var probeCount = 0
        val monitor = object : ServerHealthMonitor {
            override fun observeConnectivity(): Flow<ServerConnectivityState> =
                MutableStateFlow(ServerConnectivityState(ServerConnectionStatus.ONLINE))
            override fun requestProbe() {
                probeCount++
            }
            override suspend fun probeNow(): ServerConnectivityState =
                ServerConnectivityState(ServerConnectionStatus.ONLINE)
        }
        val vm = ServerConfigViewModel(repo, healthMonitor = monitor, enforceHttpsOnly = false)

        vm.onUrlChanged("https://a")
        assertFalse(vm.save())
        assertTrue(vm.uiState.value.isUrlInvalid)

        vm.onUrlChanged("http://192.168.1.50:8080")
        assertTrue(vm.uiState.value.showCleartextWarning)
        assertTrue(vm.save())
        assertEquals(1, probeCount)

        vm.applyPreset("https://api.abbdullaziz.online")
        assertFalse(vm.uiState.value.showCleartextWarning)
    }

    @Test
    fun clearUrl_resetsUrlInputAndProbeState() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        val vm = ServerConfigViewModel(repo, enforceHttpsOnly = false)
        assertEquals("https://api.abbdullaziz.online", vm.uiState.value.urlInput)

        vm.clearUrl()
        assertEquals("", vm.uiState.value.urlInput)
        assertEquals(null, vm.uiState.value.probeStatusOk)
    }

    @Test
    fun discoverLocalServers_populatesMdnsCandidatesAndAppliesFirstEndpoint() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        val fakeDiscovery = object : LocalServerDiscoveryRepository {
            override suspend fun discoverLocalServers(timeoutMs: Long): List<DiscoveredLocalServer> {
                return listOf(
                    DiscoveredLocalServer(
                        serviceName = "Cassy Roastery Senopati LAN",
                        host = "192.168.1.100",
                        port = 8080,
                        baseUrl = "http://192.168.1.100:8080",
                        isTls = false
                    ),
                    DiscoveredLocalServer(
                        serviceName = "Cassy Backup Appliance TLS",
                        host = "192.168.1.101",
                        port = 8443,
                        baseUrl = "https://192.168.1.101:8443",
                        isTls = true
                    )
                )
            }
        }

        val vm = ServerConfigViewModel(
            serverSettings = repo,
            localDiscovery = fakeDiscovery,
            enforceHttpsOnly = false
        )
        vm.discoverLocalServers()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.mdnsDiscoveryCompleted)
        assertFalse(vm.uiState.value.isDiscoveringMdns)
        assertEquals(2, vm.uiState.value.discoveredServers.size)
        assertEquals("http://192.168.1.100:8080", vm.uiState.value.urlInput)
    }

    @Test
    fun enforceHttpsOnly_blocksCleartextInProdAndAllowsHttps() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        val prodVm = ServerConfigViewModel(repo, enforceHttpsOnly = true)

        prodVm.onUrlChanged("http://192.168.1.100:8080")
        assertFalse(prodVm.save())
        assertTrue(prodVm.uiState.value.isUrlInvalid)
        assertTrue(prodVm.uiState.value.isCleartextBlockedInProd)
        assertEquals(ServerConfigViewModel.ERR_CLEARTEXT_PROD, prodVm.uiState.value.urlError)

        prodVm.onUrlChanged("https://pos-lokal.cassy.local")
        assertTrue(prodVm.save())
        assertFalse(prodVm.uiState.value.isCleartextBlockedInProd)
        assertEquals("https://pos-lokal.cassy.local", repo.getBaseUrl())
    }

    @Test
    fun securityUrlValidation_rejectsCredentialsZeroHostAndUnsafeMdnsExternalIp() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        val fakeDiscovery = object : LocalServerDiscoveryRepository {
            override suspend fun discoverLocalServers(timeoutMs: Long): List<DiscoveredLocalServer> {
                return listOf(
                    DiscoveredLocalServer(
                        serviceName = "Untrusted Public Host",
                        host = "8.8.8.8",
                        port = 8080,
                        baseUrl = "http://8.8.8.8:8080",
                        isTls = false
                    ),
                    DiscoveredLocalServer(
                        serviceName = "Cassy Local Appliance",
                        host = "192.168.10.25",
                        port = 8080,
                        baseUrl = "http://192.168.10.25:8080",
                        isTls = false
                    )
                )
            }
        }
        val vm = ServerConfigViewModel(repo, localDiscovery = fakeDiscovery, enforceHttpsOnly = false)

        vm.onUrlChanged("https://admin:secret@api.abbdullaziz.online")
        assertFalse(vm.save())
        assertTrue(vm.uiState.value.isUrlInvalid)

        vm.onUrlChanged("http://0.0.0.0:8080")
        assertFalse(vm.save())
        assertTrue(vm.uiState.value.isUrlInvalid)

        vm.discoverLocalServers()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showMdnsDialog)
        assertEquals(1, vm.uiState.value.discoveredServers.size)
        assertEquals("http://192.168.10.25:8080", vm.uiState.value.discoveredServers.single().baseUrl)

        vm.dismissMdnsDialog()
        assertFalse(vm.uiState.value.showMdnsDialog)
    }

    @Test
    fun discoverLocalServersFlow_emitsLatencyAndSupportsForceRescan() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        var callCount = 0
        val streamingDiscovery = object : LocalServerDiscoveryRepository {
            override suspend fun discoverLocalServers(timeoutMs: Long): List<DiscoveredLocalServer> = emptyList()

            override fun discoverLocalServersFlow(timeoutMs: Long): kotlinx.coroutines.flow.Flow<List<DiscoveredLocalServer>> =
                kotlinx.coroutines.flow.flow {
                    callCount += 1
                    emit(
                        listOf(
                            DiscoveredLocalServer(
                                serviceName = "Cassy Roastery Senopati (LAN)",
                                host = "192.168.1.100",
                                port = 8080,
                                baseUrl = "http://192.168.1.100:8080",
                                isTls = false,
                                latencyMs = 12L
                            )
                        )
                    )
                }
        }
        val vm = ServerConfigViewModel(repo, localDiscovery = streamingDiscovery, enforceHttpsOnly = false)

        vm.discoverLocalServers()
        advanceUntilIdle()
        assertEquals(1, callCount)
        assertEquals(12L, vm.uiState.value.discoveredServers.single().latencyMs)

        vm.discoverLocalServers(forceRescan = true)
        advanceUntilIdle()
        assertEquals(2, callCount)
    }

    @Test
    fun save_blocksEndpointSwitchWhenPendingOfflineOrdersExist_andClearsSessionWhenAllowed() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        var pendingOrders = 3
        var environmentResetCalls = 0
        val vm = ServerConfigViewModel(
            serverSettings = repo,
            enforceHttpsOnly = true,
            pendingOfflineOrdersCount = { pendingOrders },
            onEnvironmentChanged = { environmentResetCalls++ }
        )
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.pendingOfflineCount)

        // Attempt switching to Local Store LAN TLS while 3 offline orders are still queued
        vm.onUrlChanged("https://pos-lokal.cassy.local")
        assertFalse(vm.save())
        assertTrue(vm.uiState.value.isPendingOfflineBlocked)
        assertEquals(ServerConfigViewModel.ERR_PENDING_OFFLINE_ORDERS, vm.uiState.value.urlError)
        assertEquals("https://api.abbdullaziz.online", repo.getBaseUrl())
        assertEquals(0, environmentResetCalls)

        // Once offline queue is drained (0 pending), switching endpoint succeeds and wipes session/cache
        pendingOrders = 0
        vm.refreshPendingOfflineCount()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.pendingOfflineCount)

        assertTrue(vm.save())
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isPendingOfflineBlocked)
        assertEquals("https://pos-lokal.cassy.local", repo.getBaseUrl())
        assertEquals(1, environmentResetCalls)
    }

    @Test
    fun adminPinUnlock_gatesAdvancedModeInProd_andBlocksWhenNoOwnerSession() = runTest(testDispatcher) {
        val repo = FakeServerSettingsRepository("https://api.abbdullaziz.online")
        var hasAdminSession = false
        val verifier = com.azuredevid.cassy.domain.model.LocalPinVerifier.create("884422")
        val vm = ServerConfigViewModel(
            serverSettings = repo,
            enforceHttpsOnly = true,
            canUnlockWithPin = { hasAdminSession },
            verifyAdminPin = { pin ->
                hasAdminSession && com.azuredevid.cassy.domain.model.LocalPinVerifier.verify(pin, verifier.verifier)
            }
        )
        assertFalse(vm.uiState.value.isAdvancedUnlocked)

        // Unpaired / non-admin session cannot unlock even with valid PIN
        vm.requestUnlockAdvanced()
        assertTrue(vm.uiState.value.showAdminPinDialog)
        assertFalse(vm.uiState.value.canUnlockWithPin)
        assertEquals(ServerConfigViewModel.ERR_ADMIN_ROLE_REQUIRED, vm.uiState.value.adminPinError)
        vm.onAdminPinChanged("884422")
        assertFalse(vm.submitAdminPin())
        assertFalse(vm.uiState.value.isAdvancedUnlocked)

        // Active Owner/Manager session rejects wrong PIN and unlocks only on matching LocalPinVerifier
        hasAdminSession = true
        vm.requestUnlockAdvanced()
        assertTrue(vm.uiState.value.canUnlockWithPin)
        vm.onAdminPinChanged("123456")
        assertFalse(vm.submitAdminPin())
        assertEquals(ServerConfigViewModel.ERR_ADMIN_PIN_INVALID, vm.uiState.value.adminPinError)
        assertFalse(vm.uiState.value.isAdvancedUnlocked)

        vm.onAdminPinChanged("884422")
        assertTrue(vm.submitAdminPin())
        assertTrue(vm.uiState.value.isAdvancedUnlocked)
        assertFalse(vm.uiState.value.showAdminPinDialog)
    }
}
