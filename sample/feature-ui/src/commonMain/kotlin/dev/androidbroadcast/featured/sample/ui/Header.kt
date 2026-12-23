package dev.androidbroadcast.featured.sample.ui

import dev.androidbroadcast.featured.ConfigReader

public fun ConfigReader.headerLabel(): String = if (isCompactHeaderEnabled()) "FEATURED   /   CHECKOUT" else "FEATURED   /   2.0"
