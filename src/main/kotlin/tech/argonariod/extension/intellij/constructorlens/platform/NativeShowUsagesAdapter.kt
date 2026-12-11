package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.find.actions.ShowUsagesActionHandler
import com.intellij.find.actions.ShowUsagesManager
import com.intellij.find.actions.ShowUsagesParameters
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiClass
import com.intellij.psi.search.SearchScope
import com.intellij.ui.popup.AbstractPopup
import com.intellij.usages.Usage
import com.intellij.usages.UsageInfo2UsageAdapter
import com.intellij.usages.UsageSearcher
import com.intellij.usages.impl.UsageViewImpl
import tech.argonariod.extension.intellij.constructorlens.ImplicitConstructorTarget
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
            actionHandler.targetLanguage == JavaLanguage.INSTANCE && PsiClass::class.java.isAssignableFrom(actionHandler.targetClass) &&
                !DumbService.isDumb(usageView.project) -> {
                val target = computeReadAction {
                    ImplicitConstructorTarget.atDeclaration(parameters.editor)
                }
                target?.let { ConstructorUsageHandler(actionHandler, it) }
            }
            else -> null
        }
        if (handler != null) ConstructorUsageRules.enable(usageView)
        return super.showElementUsagesWithResult(parameters, handler ?: actionHandler, usageView)
    }
}

private class ConstructorUsageHandler(
    private val original: ShowUsagesActionHandler,
    private val target: ImplicitConstructorTarget,
) : ShowUsagesActionHandler by original {
    override fun createUsageSearcher(): UsageSearcher {
        val search = original.createUsageSearcher()
        return UsageSearcher { processor -> search.generate { usage -> processor.process(classify(usage)) } }
    }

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

    private fun classify(usage: Usage): Usage {
        if (usage !is UsageInfo2UsageAdapter) return usage
        return computeReadAction {
            val info = usage.usageInfo
            if (target.matches(info)) ConstructorUsage(info) else usage
        }
    }
}

// ReadAction.computeBlocking was introduced in 2026.1; compute has the same blocking semantics.
@Suppress("DEPRECATION")
private inline fun <T> computeReadAction(crossinline action: () -> T): T = ReadAction.compute<T, RuntimeException> { action() }
