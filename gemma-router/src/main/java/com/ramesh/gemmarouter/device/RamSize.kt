package com.ramesh.gemmarouter.device

/** RAM sizes phones are sold with, in GB. */
private val MARKETED_RAM_GB = intArrayOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 20, 24, 32, 48, 64)

/**
 * The RAM the phone was sold with, from what Android reports. Android keeps part of the RAM for
 * the system, so an 8 GB phone reports about 7 GB (the Galaxy S24 FE reports 7168 MB). Comparing
 * the reported number with a model's "needs 8 GB" would wrongly rule the model out.
 */
fun marketedRamGb(totalRamMb: Long): Int {
    val gb = totalRamMb / 1024.0
    return MARKETED_RAM_GB.firstOrNull { it >= gb - 0.05 } ?: kotlin.math.ceil(gb).toInt()
}
