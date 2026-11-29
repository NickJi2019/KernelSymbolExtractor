package io.github.nickji2019.kernelsymbolextractor.internal.model

import io.github.nickji2019.kernelsymbolextractor.api.UInt64

internal object CheckedArithmetic {
    fun add(left: UInt64, right: UInt64): UInt64? {
        val result = left.toBits() + right.toBits()
        return if (java.lang.Long.compareUnsigned(result, left.toBits()) < 0) null else UInt64.fromBits(result)
    }

    fun subtract(left: UInt64, right: UInt64): UInt64? =
        if (left.compareTo(right) < 0) null else UInt64.fromBits(left.toBits() - right.toBits())

    fun multiply(left: UInt64, right: UInt64): UInt64? {
        if (left.toBits() == 0L || right.toBits() == 0L) return UInt64.fromBits(0L)
        val maxDivisor = java.lang.Long.divideUnsigned(-1L, right.toBits())
        if (java.lang.Long.compareUnsigned(left.toBits(), maxDivisor) > 0) return null
        return UInt64.fromBits(left.toBits() * right.toBits())
    }

    fun addLength(offset: UInt64, length: UInt64, maximum: UInt64): Boolean =
        add(offset, length)?.let { it.compareTo(maximum) <= 0 } == true
}
