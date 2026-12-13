package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.icons.AllIcons
import com.intellij.usageView.UsageInfo
import com.intellij.usages.UsageInfo2UsageAdapter
import com.intellij.usages.rules.MergeableUsage
import javax.swing.Icon

internal val constructorUsageIcon: Icon
    get() = AllIcons.Nodes.Method

/** A native usage which is not classified as a read or write. */
internal class ConstructorUsage @JvmOverloads constructor(info: UsageInfo, private val mergeSameLine: Boolean = true) : UsageInfo2UsageAdapter(info) {
    override fun computeIcon(): Icon = constructorUsageIcon

    override fun merge(other: MergeableUsage): Boolean = mergeSameLine && super.merge(other)
}
