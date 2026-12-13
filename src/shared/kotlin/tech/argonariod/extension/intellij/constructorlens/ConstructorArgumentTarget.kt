package tech.argonariod.extension.intellij.constructorlens

import com.intellij.psi.PsiCall
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReference
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.search.SearchScope
import com.intellij.psi.search.searches.MethodReferencesSearch
import com.intellij.psi.util.JavaPsiRecordUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import java.util.concurrent.ConcurrentHashMap

/** Searches for calls to generated constructors that receive a value for one declared property. */
internal class ConstructorArgumentTarget private constructor(property: PsiMember) {
    private val target = SmartPointerManager.createPointer(property)

    fun search(scope: SearchScope, processor: Processor<UsageInfo>) {
        val mappings = computeReadAction { target.element?.constructorParameters().orEmpty() }
        val emitted = ConcurrentHashMap.newKeySet<UsageInfo>()
        for (mapping in mappings) {
            val finished = MethodReferencesSearch.search(mapping.constructor, scope, true).forEach(Processor { reference ->
                val argument = computeReadAction { mapping.argumentUsage(reference) }
                argument == null || !emitted.add(argument) || processor.process(argument)
            })
            if (!finished) return
        }
    }

    companion object {
        fun forProperty(property: PsiMember): ConstructorArgumentTarget? =
            property.takeIf { it.constructorParameters().isNotEmpty() }?.let(::ConstructorArgumentTarget)
    }
}

private fun PsiMember.constructorParameters(): List<ConstructorParameter> {
    val owner = containingClass ?: return emptyList()
    val constructors = when (this) {
        is PsiRecordComponent -> listOfNotNull(JavaPsiRecordUtil.findCanonicalConstructor(owner))
        is PsiField -> owner.constructors.asList()
        else -> return emptyList()
    }
    return constructors.filter { it.isImplicitConstructor() }.mapNotNull { constructor ->
        val parameters = constructor.parameterList.parameters
        // Match the field by its PSI origin, even if the generated parameter has a different name.
        val index = parameters.indexOfFirst { manager.areElementsEquivalent(it.navigationElement, this) }
        if (index >= 0) ConstructorParameter(constructor, index, parameters[index].isVarArgs) else null
    }
}

private data class ConstructorParameter(val constructor: PsiMethod, val index: Int, val varargs: Boolean) {
    fun argumentUsage(reference: PsiReference): UsageInfo? {
        val element = reference.element
        val call = PsiTreeUtil.getParentOfType(element, PsiCall::class.java, false) ?: return null
        when (call) {
            is PsiNewExpression -> {
                if (call.isArrayCreation || element !== call && element !== call.classOrAnonymousClassReference) return null
            }
            is PsiMethodCallExpression -> {
                val expression = call.methodExpression
                if (element !== expression || (expression.referenceName != "this" && expression.referenceName != "super")) return null
            }
            else -> return null
        }
        if (!constructor.manager.areElementsEquivalent(call.resolveMethod(), constructor)) return null
        val arguments = call.argumentList ?: return null
        val expressions = arguments.expressions
        val first = expressions.getOrNull(index) ?: return null
        if (!varargs || index == expressions.lastIndex) return UsageInfo(first, 0, first.textLength)

        val start = arguments.textRange.startOffset
        return UsageInfo(arguments, first.textRange.startOffset - start, expressions.last().textRange.endOffset - start)
    }
}
