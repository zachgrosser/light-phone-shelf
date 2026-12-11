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
