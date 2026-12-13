package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.project.Project
import com.intellij.usages.Usage
import com.intellij.usages.UsageGroup
import com.intellij.usages.UsageTarget
import com.intellij.usages.UsageView
import com.intellij.usages.UsageViewPresentation
import com.intellij.usages.UsageViewSettings
import com.intellij.usages.impl.UsageViewImpl
import com.intellij.usages.rules.SingleParentUsageGroupingRule
import com.intellij.usages.rules.UsageFilteringRule
import com.intellij.usages.rules.UsageFilteringRuleProvider
import com.intellij.usages.rules.UsageGroupingRule
import com.intellij.usages.rules.UsageGroupingRuleProvider
import java.util.Collections
import java.util.WeakHashMap

internal const val CONSTRUCTOR_LENS_ID = "tech.argonariod.extension.constructorlens"
private const val SHOW_CONSTRUCTORS_KEY = "$CONSTRUCTOR_LENS_ID.showConstructors"
private val enabledViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<UsageView, Boolean>()))

/** Per-popup visibility controls; the project-only filter registration cannot decide which toolbar needs the action. */
internal class ConstructorUsageRules : UsageFilteringRuleProvider {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getActiveRules(project: Project): Array<UsageFilteringRule> =
        if (areConstructorsShown(project)) UsageFilteringRule.EMPTY_ARRAY else arrayOf(HideConstructors)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun createFilteringActions(view: UsageView): Array<AnAction> {
        if (view !is UsageViewImpl || view !in enabledViews) return AnAction.EMPTY_ARRAY
        return arrayOf(ShowConstructorsAction(view.project))
    }

    companion object {
        @JvmStatic
        fun enable(view: UsageView) {
            enabledViews.add(view)
        }
    }
}

/** Preserve separate same-line results without adding a repeated text prefix to constructor rows. */
internal class ConstructorUsageGroupingProvider : UsageGroupingRuleProvider {
    override fun getActiveRules(project: Project, usageViewSettings: UsageViewSettings, presentation: UsageViewPresentation?): Array<UsageGroupingRule> =
        if (presentation?.isDetachedMode == true) arrayOf(ConstructorGrouping) else UsageGroupingRule.EMPTY_ARRAY
}

private object ConstructorGrouping : SingleParentUsageGroupingRule() {
    override fun getRank(): Int = Int.MIN_VALUE

    override fun getParentGroupFor(usage: Usage, targets: Array<out UsageTarget>): UsageGroup? =
        if (usage is ConstructorUsage) ConstructorGroup else null
}

private object ConstructorGroup : UsageGroup {
    override fun getPresentableGroupText(): String = ""

    override fun compareTo(other: UsageGroup): Int = presentableGroupText.compareTo(other.presentableGroupText)
}

private object HideConstructors : UsageFilteringRule {
    override fun isVisible(usage: Usage, targets: Array<out UsageTarget>): Boolean = usage !is ConstructorUsage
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
