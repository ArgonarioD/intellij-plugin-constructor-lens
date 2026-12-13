package tech.argonariod.extension.intellij.constructorlens.platform

import com.intellij.find.actions.ShowUsagesActionHandler
import com.intellij.find.actions.ShowUsagesManager
import com.intellij.find.actions.ShowUsagesParameters
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.project.DumbService
import com.intellij.usages.Usage
import com.intellij.usages.impl.UsageViewImpl
import tech.argonariod.extension.intellij.constructorlens.computeReadAction
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Future

internal class NativeShowUsagesAdapter : ShowUsagesManager() {
    override fun showElementUsagesWithResult(parameters: ShowUsagesParameters, actionHandler: ShowUsagesActionHandler,
                                            usageView: UsageViewImpl): Future<Collection<Usage>> {
        val handler = when {
            Proxy.isProxyClass(actionHandler.javaClass) && Proxy.getInvocationHandler(actionHandler) is LegacyUsageHandler -> actionHandler
            actionHandler.targetLanguage != JavaLanguage.INSTANCE || DumbService.isDumb(usageView.project) -> null
            else -> computeReadAction { javaConstructorSearch(parameters.editor, actionHandler.targetClass) }
                ?.let { LegacyUsageHandler(actionHandler, it).asHandler() }
        }
        if (handler != null) ConstructorUsageRules.enable(usageView)
        return super.showElementUsagesWithResult(parameters, handler ?: actionHandler, usageView)
    }
}

// The internal handler gained different scope callbacks in 251 and 252. Forward the methods exposed by the running SDK.
private class LegacyUsageHandler(private val original: ShowUsagesActionHandler, private val target: ConstructorSearch) : InvocationHandler {
    fun asHandler(): ShowUsagesActionHandler {
        val type = ShowUsagesActionHandler::class.java
        return type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type), this))
    }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val arguments = args.orEmpty()
        return try {
            when (method.name) {
                "createUsageSearcher" -> target.wrap(original.createUsageSearcher(), original.selectedScope)
                "showDialog", "withScope", "withMaximalScope" -> (method.invoke(original, *arguments) as? ShowUsagesActionHandler)
                    ?.let { LegacyUsageHandler(it, target).asHandler() }
                // This default method captures its receiver for the wider-scope restart; keep the decorated handler.
                "enableMaximalScopeSearch" -> InvocationHandler.invokeDefault(proxy, method, *arguments)
                "equals" -> proxy === arguments.single()
                "hashCode" -> System.identityHashCode(proxy)
                else -> method.invoke(original, *arguments)
            }
        } catch (exception: InvocationTargetException) {
            throw exception.targetException
        }
    }
}
