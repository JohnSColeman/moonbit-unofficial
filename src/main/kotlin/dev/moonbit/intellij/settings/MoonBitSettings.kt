package dev.moonbit.intellij.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.EnvironmentUtil

/** Application-wide: tool paths describe this machine, not one project, so they do not roam. */
@Service
@State(name = "MoonBitSettings", storages = [Storage("moonbit.xml", roamingType = RoamingType.DISABLED)])
class MoonBitSettings : PersistentStateComponent<MoonBitSettings.Options> {
    data class Options(
        var toolchainHome: String = "",
        var moonPath: String = "",
        var mooncPath: String = "",
        var lspPath: String = "",
        var moonfmtPath: String = "",
        var languageServerEnabled: Boolean = true,
        var semanticHighlighting: Boolean = true,
        var inlayHints: Boolean = true,
        var configCheckEnabled: Boolean = true,
    )

    private var options = Options()

    override fun getState() = options

    override fun loadState(state: Options) {
        options = state
    }

    fun toolchain(from: Options = options) = MoonBitToolchain(
        configuredHome = from.toolchainHome.trim(),
        overrides = mapOf(
            MoonTool.MOON to from.moonPath,
            MoonTool.MOONC to from.mooncPath,
            MoonTool.MOON_LSP to from.lspPath,
            MoonTool.MOONFMT to from.moonfmtPath,
        ),
        environment = EnvironmentUtil.getEnvironmentMap(),
        userHome = System.getProperty("user.home"),
    )

    companion object {
        @JvmStatic
        fun getInstance(): MoonBitSettings = ApplicationManager.getApplication().getService(MoonBitSettings::class.java)
    }
}
