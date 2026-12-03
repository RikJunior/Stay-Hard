package com.stayhard.app.domain.time

/**
 * Source of every `createdAt` / `updatedAt` / `deletedAt` stamp.
 *
 * Guarantees, independent of how wrong the system clock is:
 *  1. strictly increasing: now() never returns a value <= any value it returned or observed before;
 *  2. causal: after observe(x) for a stamp x seen on another device, every later now() is > x;
 *  3. bounded trust: a remote stamp more than [maxFutureSkewMillis] ahead of the local wall clock is NOT observed
 *     (a device with a clock set to 2030 cannot drag this device's stamps into 2030).
 * The high-water mark is rebuilt from the database (MAX of all stamps) at start-up, so nothing extra is persisted.
 */
class HybridClock(
    private val wall: () -> Long = System::currentTimeMillis,
    initialLast: Long = 0L,
    val maxFutureSkewMillis: Long = 24L * 3600_000L,
    val minPlausibleWallMillis: Long = BUILD_FLOOR_MILLIS,
) {
    private var last: Long = initialLast

    fun wallNow(): Long = wall()

    @Synchronized
    fun now(): Long {
        val w = wall()
        last = if (w > last) w else last + 1
        return last
    }

    @Synchronized
    fun observe(remoteStamp: Long) {
        if (!isFuture(remoteStamp) && remoteStamp > last) last = remoteStamp
    }

    fun wallLooksValid(): Boolean = wall() >= minPlausibleWallMillis

    fun isFuture(stamp: Long): Boolean = wallLooksValid() && stamp > wall() + maxFutureSkewMillis

    @Synchronized
    fun highWaterMark(): Long = last

    companion object {
        /** 2026-11-30T00:00:00Z: no genuine stamp of this app can be older than the day it was written. */
        const val BUILD_FLOOR_MILLIS = 1_795_996_800_000L
    }
}
