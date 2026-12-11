package com.zachgrosser.shelf

object Isbn {

    // Turns a typed or scanned ISBN-10 or ISBN-13 into a checked ISBN-13, or null.
    fun normalize(input: String): String? {
        val compact = input.uppercase().filter { it.isDigit() || it == 'X' }
        return when (compact.length) {
            13 -> compact.takeIf { isValid13(it) }
            10 -> compact.takeIf { isValid10(it) }?.let { to13(it) }
            else -> null
        }
    }

    // Book barcodes are EAN-13 in the 978 and 979 ranges ("Bookland").
    fun fromBarcode(value: String): String? =
        value.trim().takeIf { it.length == 13 && (it.startsWith("978") || it.startsWith("979")) }
            ?.let { normalize(it) }

    private fun isValid13(digits: String): Boolean {
        if (!digits.all { it.isDigit() }) return false
        val sum = digits.dropLast(1).mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum()
        return (10 - sum % 10) % 10 == digits.last() - '0'
    }

    private fun isValid10(chars: String): Boolean {
        if (!chars.dropLast(1).all { it.isDigit() }) return false
        val check = chars.last().let { if (it == 'X') 10 else if (it.isDigit()) it - '0' else return false }
        val sum = chars.dropLast(1).mapIndexed { i, c -> (c - '0') * (10 - i) }.sum() + check
        return sum % 11 == 0
    }

    private fun to13(isbn10: String): String {
        val body = "978" + isbn10.dropLast(1)
        val sum = body.mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum()
        return body + (10 - sum % 10) % 10
    }
}

// The barcodes on CDs, cassettes and records: UPC-A (12 digits), EAN-13 or EAN-8.
object Barcode {

    fun normalize(input: String): String? {
        val digits = input.filter { it.isDigit() }
        if (digits.length != input.count { it.isLetterOrDigit() }) return null
        return digits.takeIf { it.length in setOf(8, 12, 13) && hasValidCheckDigit(it) }
    }

    fun isIsbn(code: String) = code.length == 13 && (code.startsWith("978") || code.startsWith("979"))

    // Scanners report a UPC-A either as 12 digits or as 13 with a leading 0.
    fun variants(code: String): List<String> = when {
        code.length == 12 -> listOf(code, "0$code")
        code.length == 13 && code.startsWith("0") -> listOf(code, code.drop(1))
        else -> listOf(code)
    }

    // Weights 3 and 1 from the right, the same for every length.
    private fun hasValidCheckDigit(digits: String): Boolean {
        val sum = digits.dropLast(1).reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
        return (10 - sum % 10) % 10 == digits.last() - '0'
    }
}
