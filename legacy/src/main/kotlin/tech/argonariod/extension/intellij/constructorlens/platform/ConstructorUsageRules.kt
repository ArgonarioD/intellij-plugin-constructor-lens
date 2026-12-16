package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.openapi.project.Project
import com.intellij.usages.Usage
import com.intellij.usages.UsageTarget
import com.intellij.usages.rules.UsageFilteringRule
import com.intellij.usages.rules.UsageFilteringRuleProvider

internal class ConstructorUsageRules : UsageFilteringRuleProvider {
    override fun getApplicableRules(project: Project): Collection<UsageFilteringRule> = listOf(ConstructorFilter)
}

private object ConstructorFilter : UsageFilteringRule {
    override fun getActionId(): String = "$CONSTRUCTOR_LENS_ID.showConstructors"

    override fun isVisible(usage: Usage, targets: Array<out UsageTarget>): Boolean = HideConstructors.isVisible(usage, targets)
}
