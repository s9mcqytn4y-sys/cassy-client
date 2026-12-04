package com.azuredevid.cassy.ui.catalog

/**
 * Pure domain SKU sanitizer, validator, and suggestion generator aligned with backend
 * `catalog_service.go` (`skuPattern = ^[A-Z0-9._-]{1,64}$` and `maxItemPrice = 100_000_000`).
 */
object SkuFormatter {
    const val MAX_SKU_LENGTH = 64
    const val MAX_ITEM_PRICE_IDR = 100_000_000L
    const val MAX_PRICE_DIGITS = 9

    private val SKU_REGEX = Regex("^[A-Z0-9._-]{1,64}$")
    private val NON_ALNUM = Regex("[^A-Z0-9]+")

    /** Uppercases and strips characters outside `[A-Z0-9._-]`, capped at 64 chars. */
    fun sanitize(raw: String): String = buildString(raw.length.coerceAtMost(MAX_SKU_LENGTH)) {
        for (ch in raw.trim().uppercase()) {
            if (length >= MAX_SKU_LENGTH) break
            if (ch in 'A'..'Z' || ch in '0'..'9' || ch == '.' || ch == '_' || ch == '-') {
                append(ch)
            }
        }
    }

    /** Blank SKU is valid (optional); non-blank SKU must match backend `skuPattern`. */
    fun isValid(sku: String): Boolean {
        val trimmed = sku.trim()
        return trimmed.isEmpty() || SKU_REGEX.matches(trimmed)
    }

    /** Filters price input to digits capped at 9 characters so `toLongOrNull()` never silently overflows. */
    fun sanitizePriceDigits(raw: String): String =
        raw.filter { it.isDigit() }.trimStart('0').ifEmpty { if (raw.contains('0')) "0" else "" }.take(MAX_PRICE_DIGITS)

    /** Builds a clean human-readable SKU code like `KOP-AMER-REG` from category, product, and variant names. */
    fun suggest(categoryName: String, productName: String, variantName: String = "REG"): String {
        val catPart = tokenOf(categoryName, maxChars = 3, fallback = "MNU")
        val prodPart = productTokenOf(productName)
        val varPart = tokenOf(variantName, maxChars = 3, fallback = "REG")
        return sanitize("$catPart-$prodPart-$varPart").trim('-')
    }

    private fun tokenOf(input: String, maxChars: Int, fallback: String): String {
        val cleaned = input.uppercase().replace(NON_ALNUM, "").take(maxChars)
        return cleaned.ifEmpty { fallback }
    }

    private fun productTokenOf(productName: String): String {
        val words = productName.uppercase()
            .split(NON_ALNUM)
            .filter { it.isNotBlank() }
        if (words.isEmpty()) return "ITEM"
        return if (words.size == 1) {
            words[0].take(4)
        } else {
            words.take(2).joinToString("-") { it.take(4) }
        }
    }
}
