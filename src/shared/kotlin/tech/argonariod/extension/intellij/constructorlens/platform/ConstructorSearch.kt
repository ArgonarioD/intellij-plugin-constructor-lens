package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiField
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.search.SearchScope
import com.intellij.usageView.UsageInfo
import com.intellij.usages.UsageInfo2UsageAdapter
import com.intellij.usages.UsageSearcher
import com.intellij.util.Processor
import tech.argonariod.extension.intellij.constructorlens.ConstructorArgumentTarget
import tech.argonariod.extension.intellij.constructorlens.ImplicitConstructorTarget
import tech.argonariod.extension.intellij.constructorlens.computeReadAction
import tech.argonariod.extension.intellij.constructorlens.javaDeclarationAt
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal fun javaConstructorSearch(editor: Editor?, type: Class<*>): ConstructorSearch? {
    if (PsiClass::class.java.isAssignableFrom(type)) {
        val target = ImplicitConstructorTarget.atDeclaration(editor) ?: return null
        return object : ConstructorSearch {
            override fun classify(info: UsageInfo): UsageInfo? = info.takeIf(target::matches)
        }
    }
    if (!PsiField::class.java.isAssignableFrom(type) && !PsiRecordComponent::class.java.isAssignableFrom(type)) return null
    val property = when (val declaration = javaDeclarationAt(editor)) {
        is PsiField -> declaration
        is PsiRecordComponent -> declaration
        else -> return null
    }
    val target = ConstructorArgumentTarget.forProperty(property) ?: return null
    return object : ConstructorSearch {
        override fun supplement(scope: SearchScope, processor: Processor<UsageInfo>) = target.search(scope, processor)
    }
}

internal interface ConstructorSearch {
    val mergeClassifiedUsages: Boolean get() = true

    fun classify(info: UsageInfo): UsageInfo? = null
    fun supplement(scope: SearchScope, processor: Processor<UsageInfo>) = Unit

    fun wrap(search: UsageSearcher, scope: SearchScope): UsageSearcher = UsageSearcher { processor ->
        val stopped = AtomicBoolean()
        val emitted = ConcurrentHashMap.newKeySet<UsageInfo>()
        search.generate { usage ->
            val info = (usage as? UsageInfo2UsageAdapter)?.let { computeReadAction { classify(it.usageInfo) } }
            val keepGoing = when {
                info == null -> processor.process(usage)
                mergeClassifiedUsages -> processor.process(ConstructorUsage(info))
                else -> !emitted.add(info) || processor.process(ConstructorUsage(info, mergeSameLine = false))
            }
            if (!keepGoing) stopped.set(true)
            keepGoing
        }
        if (!stopped.get()) supplement(scope) { !emitted.add(it) || processor.process(ConstructorUsage(it, mergeSameLine = false)) }
    }
}
