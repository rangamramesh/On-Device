package com.ramesh.gemmarouter.device

import java.util.Locale

/**
 * Whether a model fits in memory on the CPU backend. On CPU the runtime keeps an unpacked copy of
 * the weights, so the model needs about twice its file size (measured on a Galaxy S24 FE:
 * Gemma 3 1B, 584 MB file, used 1,249 MB on CPU and 570 MB on GPU). When it doesn't fit, Android
 * kills the app without any error, so it must be checked before loading.
 */
object CpuMemory {
    /** Memory on CPU per byte of model file, from real runs. */
    const val FACTOR = 2.15
    /** Left free for Android and the app itself. */
    const val MARGIN_MB = 400L

    /** Memory the model needs on CPU: a value measured on this phone if there is one, else the estimate. */
    fun neededMb(fileBytes: Long, measuredMb: Long? = null): Long =
        measuredMb?.takeIf { it > 0 } ?: (fileBytes / (1024.0 * 1024.0) * FACTOR).toLong()

    fun fits(neededMb: Long, availableMb: Long): Boolean = neededMb + MARGIN_MB <= availableMb

    /** "On CPU this model needs about 7.5 GB, and about 3.1 GB is free. Use GPU." */
    fun reason(neededMb: Long, availableMb: Long): String =
        "On CPU this model needs about ${gb(neededMb)} of memory, and this phone has about ${gb(availableMb)} free. Use GPU."

    private fun gb(mb: Long) = String.format(Locale.ROOT, "%.1f GB", mb / 1024.0)
}
