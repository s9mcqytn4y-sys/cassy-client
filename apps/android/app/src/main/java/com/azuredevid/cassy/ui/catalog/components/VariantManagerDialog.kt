package com.azuredevid.cassy.ui.catalog.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.azuredevid.cassy.R
import com.azuredevid.cassy.data.model.CatalogProduct
import com.azuredevid.cassy.data.model.CatalogVariant
import com.azuredevid.cassy.data.model.VariantUpsertInput
import com.azuredevid.cassy.ui.catalog.CatalogManagementUiEffect
import com.azuredevid.cassy.ui.catalog.SkuFormatter
import com.azuredevid.cassy.ui.designsystem.CassyDimens
import com.azuredevid.cassy.ui.designsystem.CassyModalDialog
import com.azuredevid.cassy.ui.designsystem.CassyPrimaryButton
import com.azuredevid.cassy.ui.designsystem.CassySecondaryButton
import com.azuredevid.cassy.ui.designsystem.CassyTextField
import kotlinx.coroutines.flow.SharedFlow
import java.text.NumberFormat

@Composable
fun VariantManagerDialog(
    product: CatalogProduct,
    rupiahFormat: NumberFormat,
    isSubmitting: Boolean,
    effects: SharedFlow<CatalogManagementUiEffect>,
    onDismiss: () -> Unit,
    onSaveVariant: (String?, VariantUpsertInput) -> Unit,
    onArchiveVariant: (CatalogVariant) -> Unit
) {
    var editingVariantId by rememberSaveable(product.id) { mutableStateOf<String?>(null) }
    var name by rememberSaveable(product.id) { mutableStateOf("") }
    var sku by rememberSaveable(product.id) { mutableStateOf("") }
    var priceText by rememberSaveable(product.id) { mutableStateOf("") }
    var isDefault by rememberSaveable(product.id) { mutableStateOf(false) }

    val parsedPrice = priceText.toLongOrNull()
    val priceOutOfRange = parsedPrice != null && parsedPrice > SkuFormatter.MAX_ITEM_PRICE_IDR

    LaunchedEffect(effects) {
        effects.collect { effect ->
            if (effect is CatalogManagementUiEffect.VariantSaved) {
                editingVariantId = null
                name = ""
                sku = ""
                priceText = ""
                isDefault = false
            }
        }
    }

    CassyModalDialog(
        title = "${stringResource(R.string.catalog_btn_variants)}: ${product.name}",
        icon = Icons.Rounded.Tune,
        maxWidth = CassyDimens.ModalWidthStandard,
        dismissEnabled = !isSubmitting,
        onDismissRequest = onDismiss,
        footer = {
            if (editingVariantId != null) {
                CassySecondaryButton(
                    text = stringResource(R.string.catalog_variant_btn_add),
                    onClick = {
                        editingVariantId = null
                        name = ""
                        sku = ""
                        priceText = ""
                        isDefault = false
                    },
                    enabled = !isSubmitting
                )
            }
            CassySecondaryButton(
                text = stringResource(R.string.catalog_btn_cancel),
                onClick = onDismiss,
                enabled = !isSubmitting
            )
        }
    ) {
        product.variants.forEach { variant ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (variant.isDefault) {
                            stringResource(R.string.catalog_variant_default, variant.name)
                        } else {
                            variant.name
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val basePriceLabel = "Rp ${rupiahFormat.format(variant.price)}"
                    Text(
                        text = if (variant.sku.isNotBlank()) "$basePriceLabel · SKU ${variant.sku}" else basePriceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    IconButton(
                        onClick = {
                            editingVariantId = variant.id
                            name = variant.name
                            sku = variant.sku
                            priceText = variant.price.toString()
                            isDefault = variant.isDefault
                        },
                        modifier = Modifier.defaultMinSize(
                            minWidth = CassyDimens.TouchTargetMin,
                            minHeight = CassyDimens.TouchTargetMin
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.catalog_variant_edit)
                        )
                    }
                    if (!variant.isDefault) {
                        IconButton(
                            onClick = { onArchiveVariant(variant) },
                            modifier = Modifier.defaultMinSize(
                                minWidth = CassyDimens.TouchTargetMin,
                                minHeight = CassyDimens.TouchTargetMin
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = stringResource(R.string.catalog_btn_archive)
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        CassyTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.catalog_variant_name_label)
        )
        com.azuredevid.cassy.ui.designsystem.CassyRupiahTextField(
            valueDigits = priceText,
            onValueDigitsChange = { priceText = SkuFormatter.sanitizePriceDigits(it) },
            label = stringResource(R.string.catalog_variant_price_label),
            maxDigits = 9,
            isError = priceOutOfRange,
            supportingText = when {
                priceOutOfRange -> stringResource(R.string.catalog_msg_price_out_of_range)
                parsedPrice != null -> stringResource(R.string.catalog_price_preview_rp, rupiahFormat.format(parsedPrice))
                else -> null
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceSm),
            verticalAlignment = Alignment.Top
        ) {
            CassyTextField(
                value = sku,
                onValueChange = { sku = SkuFormatter.sanitize(it) },
                label = stringResource(R.string.catalog_field_sku),
                supportingText = stringResource(R.string.catalog_field_sku_helper),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii
                ),
                modifier = Modifier.weight(1f)
            )
            AssistChip(
                onClick = {
                    sku = SkuFormatter.suggest(
                        categoryName = product.categoryName,
                        productName = product.name,
                        variantName = name.ifBlank { "VAR" }
                    )
                },
                label = { Text(stringResource(R.string.catalog_btn_generate_sku)) },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
            )
        }
        CassyPrimaryButton(
            text = stringResource(
                if (editingVariantId == null) {
                    R.string.catalog_variant_btn_add
                } else {
                    R.string.catalog_variant_btn_update
                }
            ),
            loading = isSubmitting,
            onClick = {
                val price = parsedPrice ?: return@CassyPrimaryButton
                val currentVariant = product.variants.firstOrNull { it.id == editingVariantId }
                onSaveVariant(
                    editingVariantId,
                    VariantUpsertInput(
                        name = name,
                        sku = SkuFormatter.sanitize(sku),
                        price = price,
                        isDefault = isDefault,
                        isAvailable = currentVariant?.available ?: true
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
