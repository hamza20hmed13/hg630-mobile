package com.example.hg630

data class Device(
    val hostName: String,
    val mac: String,
    val ip: String,
    val active: Boolean,
    val interfaceName: String,
    val rssi: String
)
