package com.miletrack.app.data.geocode

object AddressQueryVariants {
    fun build(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.length < 3) return emptyList()
        val variants = linkedSetOf(trimmed)
        val withoutCountry = trimmed.replace(
            Regex(",?\\s*(USA|U\\.S\\.A\\.|United States of America|United States)\\s*$", RegexOption.IGNORE_CASE),
            "",
        ).trim()
        if (withoutCountry.isNotEmpty() && withoutCountry != trimmed) {
            variants += withoutCountry
        }
        val withoutZip = withoutCountry.replace(Regex(",?\\s*\\d{5}(-\\d{4})?\\s*$"), "").trim()
        if (withoutZip.isNotEmpty() && withoutZip != withoutCountry) {
            variants += withoutZip
        }
        val parts = withoutZip.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            val street = parts[0]
            val city = parts[1]
            val state = parts[2].replace(Regex("\\d.*"), "").trim()
            if (street.isNotEmpty() && city.isNotEmpty() && state.isNotEmpty()) {
                variants += "$street, $city, $state"
            }
        }
        if (parts.size >= 2) {
            variants += "${parts[0]}, ${parts[1]}"
        }
        return variants.toList()
    }

    data class StructuredAddress(
        val street: String?,
        val city: String?,
        val state: String?,
        val postalCode: String?,
    )

    fun parseStructured(query: String): StructuredAddress? {
        val parts = query.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val street = parts.firstOrNull()
        val city = parts.getOrNull(1)
        val stateZip = parts.getOrNull(2).orEmpty()
        val zipMatch = Regex("(\\d{5})(?:-\\d{4})?").find(stateZip)
        val postal = zipMatch?.groupValues?.get(1)
        val state = stateZip.replace(Regex("\\d{5}(-\\d{4})?.*"), "").trim().ifEmpty { null }
        return StructuredAddress(street, city, state, postal)
    }
}