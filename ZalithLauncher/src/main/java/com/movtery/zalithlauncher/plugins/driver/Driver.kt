package com.movtery.zalithlauncher.plugins.driver

data class Driver(val driver: String, val path: String,
    /** Set only for imported drivers */
    val directory: String? = null,
    val library: String? = null)
