package dev.moonbit.intellij

import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.util.ui.UIUtil
import org.junit.Assert.assertThrows
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.moonbit.intellij.lang.MoonBitConfigFileType
import dev.moonbit.intellij.lang.MoonBitFileType
import dev.moonbit.intellij.lang.MoonBitInterfaceFileType
import dev.moonbit.intellij.lsp.MoonBitLspIntegrationProvider
import dev.moonbit.intellij.settings.MoonBitConfigurable
import dev.moonbit.intellij.settings.MoonBitSettings

/** Checks the plugin.xml wiring inside a headless IDE. */
class MoonBitIdeIntegrationTest : BasePlatformTestCase() {
    fun testFileTypes() {
        mapOf(
            "a.mbt" to MoonBitFileType, "a.mbtp" to MoonBitFileType, "a.mbti" to MoonBitInterfaceFileType,
            "moon.pkg" to MoonBitConfigFileType, "moon.mod" to MoonBitConfigFileType,
        ).forEach { (name, expected) ->
            assertEquals(name, expected, myFixture.configureByText(name, "").fileType)
        }
    }

    fun testIconResourcesAreBundled() {
        listOf("/icons/moonbit.png" to 16, "/icons/moonbit@2x.png" to 32).forEach { (path, size) ->
            val stream = checkNotNull(MoonBitFileType::class.java.getResourceAsStream(path)) { path }
            assertEquals(path, size, stream.use { javax.imageio.ImageIO.read(it) }.width)
        }
    }

    fun testSettingsPageSitsUnderLanguagesAndFrameworks() {
        val extension = com.intellij.openapi.options.Configurable.APPLICATION_CONFIGURABLE.extensionList
            .single { it.id == MoonBitConfigurable.ID }
        assertEquals("language", extension.parentId)

        val configurable = MoonBitConfigurable()
        try {
            assertNotNull(configurable.createComponent())
            configurable.reset()
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testRejectedPathsAreNotSaved() {
        val settings = MoonBitSettings.getInstance()
        val before = settings.state.copy()
        val configurable = MoonBitConfigurable()
        try {
            val panel = checkNotNull(configurable.createComponent())
            configurable.reset()
            // In panel order: toolchain directory, then moon, moonc, moon-lsp and moonfmt.
            val fields = UIUtil.findComponentsOfType(panel, TextFieldWithBrowseButton::class.java)
            assertEquals(5, fields.size)
            fields.forEach { field ->
                val original = field.text
                field.text = "/no/such/path"
                assertThrows(ConfigurationException::class.java) { configurable.apply() }
                assertEquals(before, settings.state)
                field.text = original
            }
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testLanguageServerProviderIsRegistered() {
        val point = com.intellij.openapi.extensions.ExtensionPointName
            .create<LspIntegrationProvider>("com.intellij.platform.lsp.integrationProvider")
        assertTrue(point.extensionList.any { it is MoonBitLspIntegrationProvider })
    }

    fun testHighlightingReportsStructuralErrorInEditor() {
        myFixture.configureByText("a.mbt", "fn f() {\n  g(1\n}\n")
        assertTrue(myFixture.doHighlighting().any { it.description == "')' expected" })
    }
}
