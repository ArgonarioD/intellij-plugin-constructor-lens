package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.openapi.project.Project
import com.intellij.usages.Usage
import com.intellij.usages.UsageGroup
import com.intellij.usages.UsageTarget
import com.intellij.usages.UsageViewPresentation
import com.intellij.usages.UsageViewSettings
import com.intellij.usages.rules.SingleParentUsageGroupingRule
import com.intellij.usages.rules.UsageFilteringRule
import com.intellij.usages.rules.UsageGroupingRule
import com.intellij.usages.rules.UsageGroupingRuleProvider

internal const val CONSTRUCTOR_LENS_ID = "tech.argonariod.extension.constructorlens"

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

internal object HideConstructors : UsageFilteringRule {
    override fun isVisible(usage: Usage, targets: Array<out UsageTarget>): Boolean = usage !is ConstructorUsage
}
