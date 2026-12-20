package com.abhyasmitra.ai.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ApiClientUrlTest {

    @Test
    fun `keeps an existing scheme and trailing slash`() {
        assertEquals("http://10.0.2.2:5000/", ApiClient.normalizeBaseUrl("http://10.0.2.2:5000/"))
        assertEquals("https://api.example.com/", ApiClient.normalizeBaseUrl("https://api.example.com"))
    }

    @Test
    fun `adds http scheme when missing`() {
        assertEquals("http://192.168.1.5:5000/", ApiClient.normalizeBaseUrl("192.168.1.5:5000"))
    }

    @Test
    fun `falls back to default on blank input`() {
        assertEquals("http://10.0.2.2:5000/", ApiClient.normalizeBaseUrl("   "))
    }

    @Test
    fun `validates user supplied addresses`() {
        assertNull(ApiClient.validateBaseUrl("http://192.168.1.10:5000"))
        assertNull(ApiClient.validateBaseUrl("https://study.example.org/"))
        assertNotNull(ApiClient.validateBaseUrl(""))
        assertNotNull(ApiClient.validateBaseUrl("192.168.1.10:5000"))
        assertNotNull(ApiClient.validateBaseUrl("http://"))
        assertNotNull(ApiClient.validateBaseUrl("ftp://example.com"))
    }
}
