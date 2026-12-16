package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.find.actions.ShowUsagesActionHandler
import com.intellij.find.actions.ShowUsagesManager
import com.intellij.find.actions.ShowUsagesParameters
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.project.DumbService
import com.intellij.psi.search.SearchScope
import com.intellij.usages.Usage
import com.intellij.usages.UsageSearcher
import com.intellij.usages.impl.UsageViewImpl
import tech.argonariod.extension.intellij.constructorlens.computeReadAction
import java.util.concurrent.Future

internal class NativeShowUsagesAdapter : ShowUsagesManager() {
    override fun showElementUsagesWithResult(parameters: ShowUsagesParameters, actionHandler: ShowUsagesActionHandler,
                                            usageView: UsageViewImpl): Future<Collection<Usage>> {
        val handler = when {
            actionHandler is LegacyUsageHandler -> actionHandler
            actionHandler.targetLanguage != JavaLanguage.INSTANCE || DumbService.isDumb(usageView.project) -> null
            else -> computeReadAction { javaConstructorSearch(parameters.editor, actionHandler.targetClass) }
                ?.let { LegacyUsageHandler(actionHandler, it) }
        }
        return super.showElementUsagesWithResult(parameters, handler ?: actionHandler, usageView)
    }
}

// Newer IDEs add default methods for the scope restart. The IDE runs them on this wrapper and calls withScope below.
private class LegacyUsageHandler(private val original: ShowUsagesActionHandler, private val target: ConstructorSearch) :
    ShowUsagesActionHandler by original {
    override fun createUsageSearcher(): UsageSearcher = target.wrap(original.createUsageSearcher(), selectedScope)

    override fun showDialog(): ShowUsagesActionHandler? = original.showDialog()?.let { LegacyUsageHandler(it, target) }

    override fun withScope(searchScope: SearchScope): ShowUsagesActionHandler? = original.withScope(searchScope)?.let { LegacyUsageHandler(it, target) }
}
