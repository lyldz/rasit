package com.lyldz.rasit.util

/** Coğrafi koordinat doğrulaması: sonlu ve geçerli enlem/boylam aralığı. */
object Coordinates {
    fun isValid(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
}
