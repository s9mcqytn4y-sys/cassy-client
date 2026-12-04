package com.azuredevid.cassy.ui.catalog.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.azuredevid.cassy.R
import com.azuredevid.cassy.data.model.CatalogCategory
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.CatalogVariant
import com.azuredevid.cassy.ui.designsystem.CassyDangerButton
import com.azuredevid.cassy.ui.designsystem.CassyDimens
import com.azuredevid.cassy.ui.designsystem.CassyModalDialog
import com.azuredevid.cassy.ui.designsystem.CassySecondaryButton
import com.azuredevid.cassy.ui.theme.statusErrBg
import com.azuredevid.cassy.ui.theme.statusErrFg

sealed interface CatalogConfirmAction {
    data class DeleteCategory(val category: CatalogCategory) : CatalogConfirmAction
    data class ArchiveProduct(val product: CatalogProduct) : CatalogConfirmAction
    data class ArchiveVariant(val variant: CatalogVariant) : CatalogConfirmAction
}

@Composable
fun CatalogConfirmActionDialog(
    action: CatalogConfirmAction,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CatalogConfirmAction) -> Unit
) {
    val title: String
    val body: String
    val confirmLabel: String

    when (action) {
        is CatalogConfirmAction.DeleteCategory -> {
            title = stringResource(R.string.catalog_confirm_delete_category_title)
            body = stringResource(R.string.catalog_confirm_delete_category_body, action.category.name)
            confirmLabel = stringResource(R.string.catalog_btn_confirm_delete)
        }
        is CatalogConfirmAction.ArchiveProduct -> {
            title = stringResource(R.string.catalog_confirm_archive_product_title)
            body = stringResource(R.string.catalog_confirm_archive_product_body, action.product.name)
            confirmLabel = stringResource(R.string.catalog_btn_confirm_archive)
        }
        is CatalogConfirmAction.ArchiveVariant -> {
            title = stringResource(R.string.catalog_confirm_archive_variant_title)
            body = stringResource(R.string.catalog_confirm_archive_variant_body, action.variant.name)
            confirmLabel = stringResource(R.string.catalog_btn_confirm_archive)
        }
    }

    CassyModalDialog(
        title = title,
        icon = Icons.Rounded.Delete,
        iconContainerColor = statusErrBg(),
        iconTint = statusErrFg(),
        maxWidth = CassyDimens.ModalWidthNarrow,
        dismissEnabled = !isSubmitting,
        onDismissRequest = onDismiss,
        footer = {
            CassySecondaryButton(
                text = stringResource(R.string.catalog_btn_cancel),
                onClick = onDismiss,
                enabled = !isSubmitting
            )
            CassyDangerButton(
                text = confirmLabel,
                loading = isSubmitting,
                onClick = { onConfirm(action) }
            )
        }
    ) {
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
