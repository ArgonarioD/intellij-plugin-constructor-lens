package tech.argonariod.extension.intellij.constructorlens

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.SyntheticElement
import com.intellij.psi.impl.light.LightDefaultConstructor

internal fun PsiClass.hasImplicitDefaultConstructor(): Boolean = LightDefaultConstructor.create(this) != null

internal fun PsiMethod.implicitConstructorOwner(): PsiClass? {
    val owner = containingClass
    return if (owner is PsiAnonymousClass && isDefaultConstructor) owner.superClass ?: owner else owner
}

internal fun PsiMethod.isImplicitConstructor(): Boolean = isConstructor && (isDefaultConstructor || this is SyntheticElement || !isPhysical)

internal fun matchesImplicitCreation(owner: PsiClass, creation: PsiNewExpression): Boolean {
    val constructor = creation.resolveConstructor() ?: return false
    // Java PSI can return the default constructor even for an invalid, nonempty argument list.
    if (constructor.isDefaultConstructor && creation.argumentList?.isEmpty != true) return false
    return resolvesToImplicit(owner, constructor)
}

internal fun matchesImplicitDelegation(owner: PsiClass, call: PsiMethodCallExpression): Boolean = resolvesToImplicit(owner, call.resolveMethod())
