package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.find.actions.ShowUsagesActionHandler
import com.intellij.find.actions.ShowUsagesManager
import com.intellij.find.actions.ShowUsagesParameters
import com.intellij.lang.Language
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.search.SearchScope
import com.intellij.ui.popup.AbstractPopup
import com.intellij.usages.Usage
import com.intellij.usages.UsageSearcher
import com.intellij.usages.impl.UsageViewImpl
import tech.argonariod.extension.intellij.constructorlens.computeReadAction
import java.util.concurrent.Future

/** Adapts the result stream, leaving the native popup, action bindings, pagination, and navigation in place. */
internal class NativeShowUsagesAdapter : ShowUsagesManager() {
    override fun showElementUsagesWithResult(
        parameters: ShowUsagesParameters,
        actionHandler: ShowUsagesActionHandler,
        usageView: UsageViewImpl,
    ): Future<Collection<Usage>> {
        val handler = when {
            actionHandler is ConstructorUsageHandler -> actionHandler
            !DumbService.isDumb(usageView.project) ->
                computeReadAction { findSearch(parameters.editor, actionHandler) }?.let { ConstructorUsageHandler(actionHandler, it) }
            else -> null
        }
        if (handler != null) ConstructorUsageRules.enable(usageView)
        return super.showElementUsagesWithResult(parameters, handler ?: actionHandler, usageView)
    }

    private fun findSearch(editor: Editor?, handler: ShowUsagesActionHandler): ConstructorSearch? {
        if (handler.targetLanguage != JavaLanguage.INSTANCE) {
            return searchProviders.extensionList.firstNotNullOfOrNull { it.forDeclaration(editor, handler.targetLanguage, handler.targetClass) }
        }
        return javaConstructorSearch(editor, handler.targetClass)
    }
}

private val searchProviders = ExtensionPointName.create<ConstructorSearchProvider>("$CONSTRUCTOR_LENS_ID.constructorSearchProvider")

internal interface ConstructorSearchProvider {
    fun forDeclaration(editor: Editor?, language: Language?, targetClass: Class<*>): ConstructorSearch?
}

private class ConstructorUsageHandler(
    private val original: ShowUsagesActionHandler,
    private val target: ConstructorSearch,
) : ShowUsagesActionHandler by original {
    override fun createUsageSearcher(): UsageSearcher = target.wrap(original.createUsageSearcher(), selectedScope)

    override fun showDialog(): ShowUsagesActionHandler? = withConstructorHandling(original.showDialog())

    override fun withScope(searchScope: SearchScope): ShowUsagesActionHandler? = withConstructorHandling(original.withScope(searchScope))

    // Kotlin delegation does not forward Java default methods to the delegate.
    override fun createUsageView(project: Project): UsageViewImpl = original.createUsageView(project)

    override fun afterOpen(popup: AbstractPopup) = original.afterOpen(popup)

    override fun beforeClose(reason: String) = original.beforeClose(reason)

    // Keep the wrapper when the native callback restarts the search with a wider scope.
    @Suppress("UnstableApiUsage")
    override fun enableMaximalScopeSearch(parameters: ShowUsagesParameters): Runnable =
        super.enableMaximalScopeSearch(parameters)

    private fun withConstructorHandling(handler: ShowUsagesActionHandler?): ShowUsagesActionHandler? =
        handler?.let { ConstructorUsageHandler(it, target) }
}
