package tech.argonariod.extension.intellij.constructorlens

import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiIdentifier
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.usageView.UsageInfo

/** Resolves uses of implicit constructors belonging to one source class. */
internal class ImplicitConstructorTarget private constructor(sourceClass: PsiClass) {
    private val target = SmartPointerManager.createPointer(sourceClass)

    fun matches(info: UsageInfo): Boolean {
        val sourceClass = target.element ?: return false
        val site = info.element ?: return false
        if (site.language != JavaLanguage.INSTANCE || info.isNonCodeUsage || info.isDynamicUsage) return false

        val offset = info.navigationOffset
        val creation = PsiTreeUtil.getParentOfType(site, PsiNewExpression::class.java, false)
        if (creation != null && !creation.isArrayCreation && (site == creation || creation.classOrAnonymousClassReference.isAtName(offset))) {
            return matchesImplicitCreation(sourceClass, creation)
        }

        val reference = PsiTreeUtil.getParentOfType(site, PsiMethodReferenceExpression::class.java, false)
        if (reference != null && reference.isConstructor && isConstructorReferenceSite(reference, site, offset)) {
            return matchesConstructorReference(sourceClass, reference)
        }

        val call = PsiTreeUtil.getParentOfType(site, PsiMethodCallExpression::class.java, false) ?: return false
        val expression = call.methodExpression
        val name = expression.referenceName
        return (name == "this" || name == "super") && (site == call || expression.isAtName(offset)) && matchesImplicitDelegation(sourceClass, call)
    }

    companion object {
        @JvmStatic
        fun atDeclaration(editor: Editor?): ImplicitConstructorTarget? {
            val sourceClass = javaDeclarationAt(editor) as? PsiClass
            if (sourceClass == null || sourceClass.isInterface || sourceClass.isEnum || sourceClass is PsiTypeParameter) return null

            return if (sourceClass.constructors.any { it.isImplicitConstructor() } || sourceClass.hasImplicitDefaultConstructor()) {
                ImplicitConstructorTarget(sourceClass)
            } else {
                null
            }
        }

        private fun isConstructorReferenceSite(reference: PsiMethodReferenceExpression, site: PsiElement, offset: Int): Boolean {
            if (site == reference || reference.isAtName(offset)) return true
            val qualifier = reference.qualifierType
            return if (qualifier != null) qualifier.innermostComponentReferenceElement.isAtName(offset)
            else (reference.qualifierExpression as? PsiReferenceExpression).isAtName(offset)
        }

        private fun matchesConstructorReference(sourceClass: PsiClass, reference: PsiMethodReferenceExpression): Boolean {
            if (reference.qualifierType?.type is PsiArrayType) return false
            return when (val resolved = reference.resolve()) {
                is PsiMethod -> resolvesToImplicit(sourceClass, resolved)
                // The default no-arg constructor reference can resolve to its class rather than a light method.
                is PsiClass -> sourceClass.manager.areElementsEquivalent(sourceClass, resolved) && sourceClass.hasImplicitDefaultConstructor()
                else -> false
            }
        }

        private fun PsiJavaCodeReferenceElement?.isAtName(offset: Int): Boolean = this?.referenceNameElement?.textRange?.contains(offset) == true
    }
}

internal fun resolvesToImplicit(sourceClass: PsiClass, constructor: PsiMethod?): Boolean {
    if (constructor == null || !constructor.isImplicitConstructor()) return false
    return sourceClass.manager.areElementsEquivalent(sourceClass, constructor.implicitConstructorOwner())
}

internal fun javaDeclarationAt(editor: Editor?): PsiNameIdentifierOwner? {
    if (editor == null || editor.isDisposed) return null
    val project = editor.project ?: return null
    val file = PsiDocumentManager.getInstance(project).getPsiFile(editor.document)
    if (file !is PsiJavaFile || file is PsiCompiledElement) return null

    val offset = editor.caretModel.offset
    return file.declarationAtName(offset, offset) ?: if (offset > 0) file.declarationAtName(offset - 1, offset) else null
}

private fun PsiFile.declarationAtName(lookupOffset: Int, caretOffset: Int): PsiNameIdentifierOwner? {
    val identifier = findElementAt(lookupOffset) as? PsiIdentifier ?: return null
    val owner = identifier.parent as? PsiNameIdentifierOwner ?: return null
    return owner.takeIf { it.nameIdentifier === identifier && identifier.textRange.containsOffset(caretOffset) }
}

// ReadAction.computeBlocking was introduced in 2026.1; compute has the same blocking semantics.
@Suppress("DEPRECATION")
internal inline fun <T> computeReadAction(crossinline action: () -> T): T = ReadAction.compute<T, RuntimeException> { action() }
