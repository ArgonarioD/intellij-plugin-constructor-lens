package tech.argonariod.extension.intellij.constructorlens

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiImplicitClass
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.SyntheticElement
import com.intellij.psi.util.PsiTreeUtil

internal fun PsiClass.hasImplicitDefaultConstructor(): Boolean =
    !isRecord && this !is PsiAnonymousClass && this !is PsiImplicitClass && constructors.isEmpty()

internal fun PsiMethod.isImplicitConstructor(): Boolean = isConstructor && (this is SyntheticElement || !isPhysical)

internal fun PsiMethod.implicitConstructorOwner(): PsiClass? = containingClass

internal fun matchesImplicitCreation(owner: PsiClass, creation: PsiNewExpression): Boolean {
    val constructor = creation.resolveConstructor()
    if (constructor != null) {
        if (!resolvesToImplicit(owner, constructor)) return false
        // Starting with IDEA 2025.3, PSI can resolve an invalid argument list to a synthetic default constructor.
        return creation.argumentList?.isEmpty == true || !owner.hasImplicitDefaultConstructor()
    }
    val arguments = creation.argumentList ?: return false
    if (!owner.hasImplicitDefaultConstructor() || !arguments.isEmpty) return false
    if (owner.hasModifierProperty(PsiModifier.ABSTRACT) && creation.anonymousClass == null) return false
    val reference = creation.classOrAnonymousClassReference?.advancedResolve(false) ?: return false
    return reference.isValidResult && owner.manager.areElementsEquivalent(owner, reference.element)
}

internal fun matchesImplicitDelegation(owner: PsiClass, call: PsiMethodCallExpression): Boolean {
    val constructor = call.resolveMethod()
    if (constructor != null) return resolvesToImplicit(owner, constructor)
    if (call.methodExpression.referenceName != "super" || !call.argumentList.isEmpty || !owner.hasImplicitDefaultConstructor()) return false
    val enclosing = PsiTreeUtil.getParentOfType(call, PsiMethod::class.java) ?: return false
    return enclosing.isConstructor && owner.manager.areElementsEquivalent(owner, enclosing.containingClass?.superClass)
}
