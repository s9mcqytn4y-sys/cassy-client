package com.azuredevid.cassy.ui.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.azuredevid.cassy.ui.designsystem.CassyCard
import com.azuredevid.cassy.ui.designsystem.CassyDimens
import com.azuredevid.cassy.ui.designsystem.CassyPrimaryButton
import com.azuredevid.cassy.ui.designsystem.CassySecondaryButton
import com.azuredevid.cassy.ui.designsystem.CassyStatusBadge
import com.azuredevid.cassy.ui.designsystem.CassyToastTone
import com.azuredevid.cassy.ui.theme.CassyTheme

/**
 * Debug-only Compose Preview catalog for headless screenshot rendering (`android preview render`)
 * and Android Studio design inspection across Tablet Landscape (1280x800) and Light/Dark modes.
 */
@Preview(
    name = "CassyDesignSystem_Tablet1280_Light",
    device = "spec:width=1280dp,height=800dp,dpi=240",
    showBackground = true
)
@Composable
private fun CassyDesignSystemTabletLightPreview() {
    CassyTheme(darkTheme = false) {
        CassyDesignSystemPreviewCanvas()
    }
}

@Preview(
    name = "CassyDesignSystem_Tablet1280_Dark",
    device = "spec:width=1280dp,height=800dp,dpi=240",
    showBackground = true
)
@Composable
private fun CassyDesignSystemTabletDarkPreview() {
    CassyTheme(darkTheme = true) {
        CassyDesignSystemPreviewCanvas()
    }
}

@Preview(
    name = "CassyDesignSystem_Mobile390_Light",
    device = "spec:width=390dp,height=844dp,dpi=440",
    showBackground = true
)
@Composable
private fun CassyDesignSystemMobilePreview() {
    CassyTheme(darkTheme = false) {
        CassyDesignSystemPreviewCanvas()
    }
}

@Composable
private fun CassyDesignSystemPreviewCanvas() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(CassyDimens.SpaceXl),
            verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceLg)
        ) {
            Text(
                text = "Cassy POS Design System (Pandan / Kunyit / Putih Tulang)",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceSm),
                modifier = Modifier.fillMaxWidth()
            ) {
                CassyStatusBadge(text = "Shift Aktif", tone = CassyToastTone.SUCCESS)
                CassyStatusBadge(text = "Menunggu Kasir", tone = CassyToastTone.WARNING)
                CassyStatusBadge(text = "Offline Queue", tone = CassyToastTone.ERROR)
                CassyStatusBadge(text = "KDS Terhubung", tone = CassyToastTone.INFO)
            }
            CassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceMd)
                ) {
                    Text(
                        text = "Meja M04 - Pesanan #ORD-014",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Total Server Quote: Rp 116.150 (PB1 10% + Servis 5%)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceMd)) {
                        CassyPrimaryButton(text = "Bayar Sekarang", onClick = {})
                        CassySecondaryButton(text = "Bagi Tagihan", onClick = {})
                    }
                }
            }
        }
    }
}
