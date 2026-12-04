package com.azuredevid.cassy

import com.azuredevid.cassy.core.hardware.EscPosReceiptBuilder
import com.azuredevid.cassy.core.hardware.KdsTicketRouter
import com.azuredevid.cassy.data.local.OfflineOrderItemPayload
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.domain.repository.StorePrinter
import com.azuredevid.cassy.domain.repository.toPrinterConfig
import com.azuredevid.cassy.ui.pos.CartItem
import com.azuredevid.cassy.ui.pos.quoteRequestOf
import com.azuredevid.cassy.ui.settings.StoreSettingsUiState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmnichannelAndHardwareTest {

    @Test
    fun `byok partial update allows blank server key when serverKeyMasked exists`() {
        val withMasked = StoreSettingsUiState(
            merchantId = "G123456789",
            clientKey = "SB-Mid-client-abcdefgh1234",
            serverKey = "",
            serverKeyMasked = "SB-Mid-server-****1234"
        )
        assertTrue(withMasked.hasStoredServerKey)
        assertTrue(withMasked.canSubmitMidtransForm)

        val withoutMasked = withMasked.copy(serverKeyMasked = "")
        assertFalse(withoutMasked.hasStoredServerKey)
        assertFalse(withoutMasked.canSubmitMidtransForm)

        val invalidNewKey = withMasked.copy(serverKey = "short")
        assertFalse(invalidNewKey.canSubmitMidtransForm)
    }

    @Test
    fun `printer config preserves per-station 58mm and 80mm paper widths`() {
        val printers = listOf(
            StorePrinter(id = "p1", name = "Kasir", station = "receipt", lanAddress = "192.168.1.10:9100", paperWidthMm = 80),
            StorePrinter(id = "p2", name = "Bar Bluetooth", station = "bar", paperWidthMm = 58, transportType = "bluetooth", bluetoothMac = "AA:BB:CC:DD:EE:FF"),
            StorePrinter(id = "p3", name = "Dapur", station = "kitchen", lanAddress = "192.168.1.12:9100", paperWidthMm = 58)
        )
        val config = printers.toPrinterConfig()
        assertEquals(80, config.paperWidthMm)
        assertEquals(58, config.barPaperWidthMm)
        assertEquals(58, config.kitchenPaperWidthMm)
        assertEquals(80, config.expediterPaperWidthMm)
    }

    @Test
    fun `escpos test slip and platform delivery ticket respect 58mm ruler and tamper seal`() {
        val slip58 = EscPosReceiptBuilder(EscPosReceiptBuilder.PaperWidth.WIDTH_58MM)
            .buildTestSlip(printerName = "Bar BT", station = "bar", transportLabel = "BT AA:BB:CC:DD:EE:FF")
            .toString(Charsets.ISO_8859_1)
        assertTrue(slip58.contains("58mm (32 kol)"))
        assertTrue(slip58.contains("12345678901234567890123456789012"))

        val router = KdsTicketRouter()
        val ticket = router.buildKitchenTicket(
            stationTitle = "BARISTA",
            orderNumber = "ORD-901",
            tableOrQueue = "GoFood #GF-1842",
            items = listOf(
                KdsTicketRouter.StationItem(
                    name = "Kopi Susu",
                    quantity = 2,
                    prepStation = "bar",
                    variant = "Dingin"
                )
            ),
            deliveryMode = KdsTicketRouter.OrderDeliveryMode.PLATFORM_DELIVERY,
            paperWidth = EscPosReceiptBuilder.PaperWidth.WIDTH_58MM,
            channelName = "GoFood",
            externalOrderRef = "GF-1842"
        ).toString(Charsets.ISO_8859_1)

        assertTrue(ticket.contains("GOFOOD"))
        assertTrue(ticket.contains("GF-1842"))
        assertTrue(ticket.contains("Varian: Dingin"))
        assertTrue(ticket.contains("SEGEL KEMASAN AMAN"))
    }

    @Test
    fun `offline order item payload serializes variantId and modifiers cleanly`() {
        val json = Json { ignoreUnknownKeys = true }
        val original = OfflineOrderItemPayload(
            productId = "prod-1",
            quantity = 2,
            notes = "Less sugar",
            variantId = "var-iced",
            modifiers = listOf("mod-oat")
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<OfflineOrderItemPayload>(encoded)
        assertEquals("var-iced", decoded.variantId)
        assertEquals(listOf("mod-oat"), decoded.modifiers)
    }

    @Test
    fun `quoteRequestOf forces takeaway and forwards salesChannelId when channel selected`() {
        val product = CatalogProduct(
            id = "p-1",
            name = "Es Kopi Pandan",
            categoryId = "cat-1",
            categoryName = "Kopi",
            description = "Kopi susu pandan",
            basePriceIdr = 25_000L,
            imageUrl = "",
            prepStation = "bar"
        )
        val cart = listOf(CartItem(product = product, quantity = 1, variantId = "v-1"))
        val req = quoteRequestOf(cart = cart, orderType = "DINE-IN", salesChannelId = "ch-gofood")
        assertEquals("takeaway", req.orderType)
        assertEquals("ch-gofood", req.salesChannelId)
        assertEquals("v-1", req.items.single().variantId)
    }
}
