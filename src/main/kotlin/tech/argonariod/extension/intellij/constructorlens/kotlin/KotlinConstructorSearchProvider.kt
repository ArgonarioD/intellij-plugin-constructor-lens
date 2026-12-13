package tech.argonariod.extension.intellij.constructorlens.kotlin

import com.intellij.lang.Language
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.search.SearchScope
import com.intellij.psi.search.searches.MethodReferencesSearch
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.successfulConstructorCallOrNull
import org.jetbrains.kotlin.asJava.toLightMethods
import org.jetbrains.kotlin.idea.KotlinLanguage
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import tech.argonariod.extension.intellij.constructorlens.computeReadAction
import tech.argonariod.extension.intellij.constructorlens.platform.ConstructorSearch
import tech.argonariod.extension.intellij.constructorlens.platform.ConstructorSearchProvider

internal class KotlinConstructorSearchProvider : ConstructorSearchProvider {
    override fun forDeclaration(editor: Editor?, language: Language?, targetClass: Class<*>): ConstructorSearch? {
        if (language != KotlinLanguage.INSTANCE || editor == null || editor.isDisposed) return null
        if (!KtClass::class.java.isAssignableFrom(targetClass) && !KtParameter::class.java.isAssignableFrom(targetClass)) return null
        val project = editor.project ?: return null
        val file = PsiDocumentManager.getInstance(project).getPsiFile(editor.document) as? KtFile ?: return null
        if (file.isCompiled) return null
        val offset = editor.caretModel.offset
        val declaration = file.declarationAt(offset, offset) ?: file.declarationAt(offset - 1, offset)
        if (declaration == null || !targetClass.isInstance(declaration)) return null
        return when (declaration) {
            is KtClass -> if (declaration.hasPrimaryConstructor() && !declaration.isInterface() && !declaration.isAnnotation() && !declaration.isEnum()) {
                KotlinPrimaryConstructorSearch(declaration)
            } else null
            is KtParameter -> {
                if (!declaration.hasValOrVar()) return null
                val constructor = declaration.ownerFunction as? KtPrimaryConstructor ?: return null
                KotlinPrimaryConstructorSearch(constructor.getContainingClassOrObject() as? KtClass ?: return null, declaration)
            }
            else -> null
        }
    }
}

private fun KtFile.declarationAt(lookup: Int, caret: Int): KtNamedDeclaration? {
    if (lookup < 0) return null
    val leaf = findElementAt(lookup) ?: return null
    val declaration = leaf.parent as? KtNamedDeclaration ?: return null
    return declaration.takeIf { it.nameIdentifier == leaf && leaf.textRange.containsOffset(caret) }
}

private class KotlinPrimaryConstructorSearch(owner: KtClass, property: KtParameter? = null) : ConstructorSearch {
    private val ownerPointer = SmartPointerManager.createPointer(owner)
    private val propertyPointer = property?.let { SmartPointerManager.createPointer(it) }

    override val mergeClassifiedUsages: Boolean get() = false

    override fun classify(info: UsageInfo): UsageInfo? {
        if (propertyPointer != null || info.isNonCodeUsage || info.isDynamicUsage) return null
        return info.element?.let(::usageAt)
    }

    override fun supplement(scope: SearchScope, processor: Processor<UsageInfo>) {
        val owner = computeReadAction { ownerPointer.element } ?: return
        // Class searches already visit ordinary Kotlin references. For properties, use the same index to find constructor calls.
        if (propertyPointer != null && !ReferencesSearch.search(owner, scope).forEach(Processor { reference ->
                processReference(reference.element, processor)
            })) return

        // Kotlin's method-reference search also knows about this(...) and subclass constructor delegation.
        val methods = computeReadAction { owner.primaryConstructor?.toLightMethods().orEmpty() }
        for (method in methods) {
            if (!MethodReferencesSearch.search(method, scope, true).forEach(Processor { reference ->
                    processReference(reference.element, processor, delegationOnly = true)
                })) return
        }
    }

    private fun processReference(element: PsiElement, processor: Processor<UsageInfo>, delegationOnly: Boolean = false): Boolean {
        val usage = computeReadAction { usageAt(element, delegationOnly) }
        return usage == null || processor.process(usage)
    }

    @Suppress("DEPRECATION") // The call-resolution API shared by the supported Kotlin plugins.
    private fun usageAt(element: PsiElement, delegationOnly: Boolean = false): UsageInfo? {
        val owner = ownerPointer.element ?: return null
        val property = propertyPointer?.let { it.element ?: return null }
        val call = PsiTreeUtil.getParentOfType(element, KtCallElement::class.java, false) ?: return null
        if (delegationOnly && call !is KtConstructorDelegationCall) return null
        if (call is KtConstructorDelegationCall && call.isImplicit) return null
        val callee = call.calleeExpression ?: return null
        val anchor = if (callee is KtConstructorCalleeExpression) callee.constructorReferenceExpression ?: return null else callee
        if (element !== call && element !== callee && element !== anchor) return null

        return analyze(call) {
            val resolved = call.resolveToCall()?.successfulConstructorCallOrNull() ?: return@analyze null
            val constructor = resolved.partiallyAppliedSymbol.signature.symbol
            if (!constructor.isPrimary) return@analyze null
            val declaration = (constructor.psi as? KtPrimaryConstructor)?.getContainingClassOrObject() ?: constructor.psi
            if (declaration != null) {
                if (!owner.manager.areElementsEquivalent(declaration, owner)) return@analyze null
            } else {
                val classId = owner.getClassId() ?: return@analyze null
                if (constructor.containingClassId != classId) return@analyze null
            }
            if (property == null) return@analyze UsageInfo(anchor, 0, anchor.textLength)

            val arguments = resolved.argumentMapping.filterValues { owner.manager.areElementsEquivalent(it.symbol.psi, property) }.keys
            val first = arguments.minByOrNull { it.textRange.startOffset } ?: return@analyze null
            if (arguments.size == 1) return@analyze UsageInfo(first, 0, first.textLength)
            val last = arguments.maxOf { it.textRange.endOffset }
            val list = call.valueArgumentList ?: return@analyze null
            val start = list.textRange.startOffset
            UsageInfo(list, first.textRange.startOffset - start, last - start)
        }
    }
}
