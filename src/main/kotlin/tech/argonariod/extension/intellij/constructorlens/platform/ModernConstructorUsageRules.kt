package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.project.Project
import com.intellij.usages.UsageView
import com.intellij.usages.impl.UsageViewImpl
import com.intellij.usages.rules.UsageFilteringRule
import com.intellij.usages.rules.UsageFilteringRuleProvider
import java.util.Collections
import java.util.WeakHashMap

private const val SHOW_CONSTRUCTORS_KEY = "$CONSTRUCTOR_LENS_ID.showConstructors"

/** The refresh topic is public on this release line; keep the action scoped to enhanced popups. */
internal class ModernConstructorUsageRules : UsageFilteringRuleProvider {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getActiveRules(project: Project): Array<UsageFilteringRule> =
        if (areConstructorsShown(project)) UsageFilteringRule.EMPTY_ARRAY else arrayOf(HideConstructors)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun createFilteringActions(view: UsageView): Array<AnAction> =
        if (view is UsageViewImpl && view in enabledViews) arrayOf(ShowConstructorsAction(view.project)) else AnAction.EMPTY_ARRAY

    companion object {
        private val enabledViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<UsageView, Boolean>()))

        fun enable(view: UsageView) {
            enabledViews.add(view)
        }
    }
}

private class ShowConstructorsAction(private val project: Project) :
    ToggleAction("Show Constructor Usages", "Show constructor calls and arguments identified by Constructor Lens", constructorUsageIcon) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun isSelected(e: AnActionEvent): Boolean = areConstructorsShown(project)

    override fun setSelected(e: AnActionEvent, state: Boolean) {
        PropertiesComponent.getInstance(project).setValue(SHOW_CONSTRUCTORS_KEY, state, true)
        project.messageBus.syncPublisher(UsageFilteringRuleProvider.RULES_CHANGED).run()
    }
}

private fun areConstructorsShown(project: Project): Boolean = PropertiesComponent.getInstance(project).getBoolean(SHOW_CONSTRUCTORS_KEY, true)
