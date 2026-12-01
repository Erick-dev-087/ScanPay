package com.scanpay.server.db

import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

/** Read-only Data API connectivity check; no schema changes or payment requests. */
fun main() {
    try {
        AstraCassandraClient.connect(migrate = false)
        check(runBlocking { AstraCassandraClient.ping() })
        println("Astra Data API connection verified")
    } catch (error: Exception) {
        System.err.println("Astra connection failed: ${error.javaClass.simpleName}. Check the Data API URL, token and collections.")
        exitProcess(1)
    } finally {
        AstraCassandraClient.close()
    }
}
