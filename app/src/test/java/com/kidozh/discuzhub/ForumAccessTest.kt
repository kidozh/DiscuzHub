package com.kidozh.discuzhub

import com.kidozh.discuzhub.hub.forumLogin
import com.kidozh.discuzhub.utilities.ForumAddress
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ForumAccessTest {
    @Test fun pastedForumPagesKeepTheirInstallationDirectory() {
        assertEquals("http://www.ing10bbs.com", ForumAddress.base("http://www.ing10bbs.com/forum.php"))
        assertEquals("https://example.org/bbs", ForumAddress.base("example.org/bbs/forum.php?mod=viewthread&tid=5#reply"))
        assertEquals("https://example.org/bbs", ForumAddress.base(" //example.org/bbs/api/mobile/index.php?version=4 "))
        assertEquals("https://example.org:8443", ForumAddress.base("https://example.org:8443/thread-1-1-1.html"))
        for (bad in listOf("", "file:///tmp/test", "https://user:pass@example.org", "ftp://example.org", "a b"))
            assertNull(ForumAddress.base(bad))
    }

    private val calls = mutableListOf<String>()
    private val identity = """{"Variables":{"member_uid":"42","member_username":"River","extra":"field"}}"""
    private fun login(first: String, next: String = identity, code: Int = 200, cookies: Boolean = true) =
        forumLogin("https://example.org/bbs", OkHttpClient.Builder().cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
            override fun loadForRequest(url: HttpUrl) = if (!cookies) emptyList()
                else listOf(Cookie.Builder().domain(url.host).name("session").value("value").build())
        }).addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/bbs/api/mobile/index.php", request.url.encodedPath)
            calls += request.method + " " + request.url.queryParameter("module")
            val post = request.method == "POST"
            if (!post) assertNull(request.body)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Test")
                .code(if (post) code else 200).header("Set-Cookie", "session=value; Path=/")
                .body((if (post) first else next).toResponseBody()).build()
        }.build(), mapOf("username" to "River", "password" to "dummy"))

    @Test fun emptyLoginChecksTheSessionOnceWithoutRepeatingThePassword() {
        val result = login("", code = 204)
        assertEquals("login_succeed", result?.message?.key)
        assertEquals(42, result?.variables?.member_uid)
        assertEquals(listOf("POST login", "GET forumindex"), calls)
    }

    @Test fun explicitFailureIsPreserved() {
        assertEquals("login_seccheck", login("""{"Message":{"messageval":"login_seccheck","messagestr":"captcha"}}""")?.message?.key)
        assertEquals(listOf("POST login"), calls)
    }

    @Test fun normalLoginDoesNotNeedAnotherRequest() {
        val result = login(identity.dropLast(1) + ""","Message":{"messageval":"login_succeed//bbs"}}""")
        assertEquals("login_succeed", result?.message?.key)
        assertEquals(listOf("POST login"), calls)
    }

    @Test fun anInvalidSessionRedirectOrWrongAccountNeverSignsIn() {
        assertNull(login("", identity.replace("River", "Other")))
        assertNull(login("", identity.replace("42", "0")))
        assertNull(login(" ", "<html>blocked</html>"))
        assertNull(login("", cookies = false))
        assertNull(login("", code = 307))
        assertEquals(5, calls.count { it.startsWith("POST") })
        assertEquals(3, calls.count { it.startsWith("GET") })
    }
}
