package com.example.multi.data.account

import com.example.multi.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Which AI Multi a build signs in to (ARCHITECTURE.md, "The address is the build's"). Release builds get the real one
 * (#846), and so does the debug build that CI publishes for the owner's phone (#854). Every other debug build, these
 * tests' too, uses the AI Multi on the PC, so nothing tests against production, and only that one may use http.
 */
class AiMultiAddressTest {

    private val repo = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "DESIGN.md").isFile }

    @Test
    fun debugBuilds_signInToTheAiMultiOnThePc() {
        // 10.0.2.2 is the PC, seen from the Android emulator. Only CI's publish job passes -PmultiAiMultiUrl.
        assertEquals("http://10.0.2.2:3000", BuildConfig.AI_MULTI_URL)
    }

    @Test
    fun releaseBuilds_signInToTheSameAiMultiAsTheOwnersPhone() {
        // The unit tests are the debug build's, so this reads the address where the release build and CI name it.
        val release = File(repo, "app/build.gradle.kts").only(Regex("""val aiMultiUrl = "(.*)""""))
        val phone = File(repo, ".github/workflows/ci.yml").only(Regex("""AI_MULTI_URL: (https://\S+)"""))
        assertEquals(phone, release)
    }

    @Test
    fun httpWorksOnlyWithThePc_andTheRealAiMultiIsHttpsWithTheCertificatesAndroidTrusts() {
        val config = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(repo, "app/src/debug/res/xml/network_security_config.xml")).documentElement
        // No base-config, debug-overrides or trust anchors: everything but the PC keeps Android's own rules, which
        // allow no http and trust the certificate authorities that Android does.
        val local = config.elements().single()
        assertEquals("domain-config", local.tagName)
        assertEquals("true", local.getAttribute("cleartextTrafficPermitted"))
        val domain = local.elements().single()
        assertEquals("domain", domain.tagName)
        assertEquals("10.0.2.2" to "false", domain.textContent.trim() to domain.getAttribute("includeSubdomains"))
    }

    /** What [pattern]'s group matches, in the one place of the file that has it. */
    private fun File.only(pattern: Regex): String = pattern.findAll(readText()).single().groupValues[1]

    private fun Element.elements(): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
}
