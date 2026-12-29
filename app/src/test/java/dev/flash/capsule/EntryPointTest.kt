package dev.flash.capsule

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class EntryPointTest {
    private fun attr(file: String, path: String): String {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/$file"))
        return XPathFactory.newInstance().newXPath().evaluate(path, doc)
    }

    @Test fun shortcutTargetsMatchBuildType() {
        for ((variant, suffix) in mapOf("main" to "", "benchmark" to ".bench")) {
            val file = "$variant/res/xml/shortcuts.xml"
            val intent = "/shortcuts/shortcut/intent"
            assertEquals("dev.flash.capsule$suffix", attr(file, "$intent/@*[name()='android:targetPackage']"))
            assertEquals("dev.flash.capsule.MainActivity", attr(file, "$intent/@*[name()='android:targetClass']"))
            assertEquals(QUICK, attr(file, "$intent/@*[name()='android:action']"))
        }
    }

    @Test fun externalQuickIntentHasMatchingFilter() {
        val activity = "/manifest/application/activity[@*[name()='android:name']='.MainActivity']"
        val filter = "$activity/intent-filter[action/@*[name()='android:name']='$QUICK']"
        assertEquals("android.intent.category.DEFAULT",
            attr("main/AndroidManifest.xml", "$filter/category/@*[name()='android:name']"))
    }
}
