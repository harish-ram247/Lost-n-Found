package com.lostnfound.app.ui.auth

import com.lostnfound.app.ui.auth.AuthViewModel.Companion.validate
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {

    @Test
    fun `accepts a campus email`() {
        assertNull(validate("student@citchennai.net", "secret123", creatingAccount = true))
        assertNull(validate("Student@CITCHENNAI.NET", "x", creatingAccount = false))
    }

    @Test
    fun `rejects other domains, including look-alikes`() {
        assertNotNull(validate("someone@gmail.com", "secret123", creatingAccount = true))
        assertNotNull(validate("someone@evilcitchennai.net", "secret123", creatingAccount = true))
        assertNotNull(validate("someone@citchennai.net.evil.com", "secret123", creatingAccount = true))
    }

    @Test
    fun `new accounts need 8 or more characters`() {
        assertNotNull(validate("a@citchennai.net", "short", creatingAccount = true))
        assertNotNull(validate("a@citchennai.net", "", creatingAccount = false))
    }
}
