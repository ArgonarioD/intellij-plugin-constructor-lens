package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.icons.AllIcons
import com.intellij.usageView.UsageInfo
import com.intellij.usages.UsageInfo2UsageAdapter
import javax.swing.Icon

internal val constructorUsageIcon: Icon
    get() = AllIcons.Nodes.Method

/** A native usage which is not classified as a read or write. */
internal class ConstructorUsage(info: UsageInfo) : UsageInfo2UsageAdapter(info) {
    override fun computeIcon(): Icon = constructorUsageIcon
}
