package com.scanpay.app.data.api

import com.scanpay.app.utils.SessionManager
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.TimeUnit

class AuthInterceptor(private val sessionManager: SessionManager) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()

        if (original.header("No-Authentication") != null) {
            val newRequest = original.newBuilder()
                .removeHeader("No-Authentication")
                .build()
            // Give registration/login time to reach a sleeping hosted backend.
            return chain.withReadTimeout(90, TimeUnit.SECONDS).proceed(newRequest)
        }

        val token = sessionManager.getAuthToken()
        val requestBuilder = original.newBuilder()

        if (!token.isNullOrBlank()) {
            requestBuilder.header("Authorization", "Bearer $token")
        }

        return chain.proceed(requestBuilder.build())
    }
}

