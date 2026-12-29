package org.opira.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoInterfaceDeclaration
import com.lemonappdev.konsist.api.declaration.KoParameterDeclaration

/** A function, or a class, that receives more port functions than it needs. */
internal data class Surplus(val receiver: String, val needed: Set<String>, val neverNeeded: Set<String>) {

    /** Names the shorter list: what to declare instead, or what to remove. */
    override fun toString(): String {
        val advice = if (needed.size < neverNeeded.size) "It needs only: ${needed.listed()}" else "Never needed: ${neverNeeded.listed()}"
        return "$receiver receives ${needed.size + neverNeeded.size} port functions and needs ${needed.size}. $advice"
    }

    private fun Set<String>.listed() = sorted().joinToString()
}

/**
 * Compares what the functions of [scope] receive through their ports with what they need: the port functions they call
 * themselves, and those of every function they call. A class counts too, with the ports of its constructor.
 *
 * Konsist reads the declarations. The calls are read in the text of the bodies, so this knows names, not types: a
 * called function is looked up in the same file, then in the same package and the imports. A port kept in a local
 * variable is not followed: the function is then reported although it is right.
 */
internal class PortNeeds(scope: KoScope) {

    private val ports: Map<String, KoInterfaceDeclaration> = scope.interfaces()
        .filter { it.residesInPackage("..ports.outbound..") && !it.hasSealedModifier }
        .associateBy { it.name }

    private val receivers: List<Receiver> =
        (scope.functions().filter { it.hasBlockBody || it.hasExpressionBody }.map(::receiver) + scope.classes().map(::receiver))
            .filter { it.ports.isNotEmpty() }

    private val callees: Map<Receiver, Set<Receiver>> = receivers.associateWith(::calledBy)

    fun surpluses(): List<Surplus> = receivers.mapNotNull { receiver ->
        val received = receiver.ports.flatMap { functionsOf(it.type) }.toSet()
        val needed = received intersect reachableFrom(setOf(receiver)).flatMap(::usedDirectly).toSet()
        if (needed == received) null else Surplus(receiver.toString(), needed, neverNeeded = received - needed)
    }

    /** What a value of the port or group [type] can do. A port with a single function is named after its type. */
    private fun functionsOf(type: String): Set<String> {
        val port = ports[type] ?: return emptySet()
        val own = if (port.hasFunModifier) listOf(type) else port.functions().map { "$type.${it.name}" }
        val inherited = port.parents().flatMap { functionsOf(it.name) }
        val held = port.properties().flatMap { functionsOf(it.type?.name.orEmpty()) }
        return (own + inherited + held).toSet()
    }

    /** What calling [function] on a value of [type] uses. A `fun interface` may offer shorter forms of its one function. */
    private fun usedBy(type: String, function: String): Set<String> {
        val port = ports[type] ?: return emptySet()
        return when {
            port.functions().none { it.name == function } -> port.parents().flatMap { usedBy(it.name, function) }.toSet()
            port.hasFunModifier -> setOf(type)
            else -> setOf("$type.$function")
        }
    }

    private fun usedDirectly(receiver: Receiver): Set<String> = receiver.ports.flatMap { (val name, val type) ->
        // `name(…)`, `name { … }`, `name.function(…)`, `name::function`, or the same through the ports a group holds.
        Regex("""(?<![\w.])$name\b((?:(?:\?\.|\.|::)\w+)*)(\s*[({])?""").findAll(receiver.body).flatMap { use ->
            val path = use.groupValues[1].split("?.", ".", "::").filter(String::isNotEmpty)
            used(type, path, isCalled = use.groupValues[2].isNotEmpty())
        }
    }.toSet()

    private tailrec fun used(type: String, path: List<String>, isCalled: Boolean): Set<String> {
        val held = path.firstOrNull()?.let { first -> ports[type]?.properties()?.firstOrNull { it.name == first } }
        return when {
            path.isEmpty() -> if (isCalled) usedBy(type, "invoke") else emptySet()
            held == null -> usedBy(type, path.first())
            else -> used(held.type?.name.orEmpty(), path.drop(1), isCalled)
        }
    }

    private fun calledBy(caller: Receiver): Set<Receiver> =
        Regex("""(\.|::)?\b(\w+)(\s*[({])?""").findAll(caller.body)
            .filter { it.groupValues[1] == "::" || it.groupValues[3].isNotEmpty() }
            .flatMap { call -> called(call.groupValues[2], caller).filter { call.groupValues[1] != "." || it.isCalledOnAValue } }
            .toSet()

    private fun called(name: String, caller: Receiver): List<Receiver> {
        val candidates = receivers.filter { it.name == name && it !== caller }
        return candidates.filter { it.file.path == caller.file.path }
            .ifEmpty { candidates.filter { !it.isPrivate && it.isVisibleFrom(caller.file) } }
    }

    private tailrec fun reachableFrom(found: Set<Receiver>): Set<Receiver> {
        val further = found + found.flatMap(callees::getValue)
        return if (further.size == found.size) found else reachableFrom(further)
    }

    private fun receiver(function: KoFunctionDeclaration) = Receiver(
        name = function.name,
        file = function.containingFile,
        isPrivate = function.hasPrivateModifier,
        isCalledOnAValue = function.receiverType != null || !function.isTopLevel,
        ports = (function.contextParameters.map { NamedPort(it.name, it.type.name) } + function.parameters.map(::namedPort))
            .filter { it.type in ports },
        // Without its own name, or it would count as a call.
        body = function.text.withoutComments().replaceFirst(Regex("""\bfun\b[^(]*\b${function.name}\s*\("""), "("),
    )

    private fun receiver(declaration: KoClassDeclaration) = Receiver(
        name = declaration.name,
        file = declaration.containingFile,
        isPrivate = declaration.hasPrivateModifier,
        isCalledOnAValue = false,
        ports = declaration.primaryConstructor?.parameters.orEmpty().map(::namedPort).filter { it.type in ports },
        body = declaration.text.withoutComments().replaceFirst(Regex("""\bclass\s+${declaration.name}\b"""), ""),
    )
}

/** A port as it is received. Several can have the same name: `_`. */
private data class NamedPort(val name: String, val type: String)

private fun namedPort(parameter: KoParameterDeclaration) = NamedPort(parameter.name, parameter.type.name)

/** A function or a class that receives [ports], and the text of its [body]. */
private class Receiver(
    val name: String,
    val file: KoFileDeclaration,
    val isPrivate: Boolean,
    /** An extension or a member, found after a dot. */
    val isCalledOnAValue: Boolean,
    val ports: List<NamedPort>,
    val body: String,
) {
    fun isVisibleFrom(caller: KoFileDeclaration): Boolean {
        val home = file.packagee?.name.orEmpty()
        return caller.packagee?.name.orEmpty() == home || caller.hasImport { it.name == "$home.$name" }
    }

    /** The file is named too: both collection engines have a `takeUpPausedSession`. */
    override fun toString() = "${file.name}.$name"
}

private fun String.withoutComments() = replace(Regex("""/\*[\s\S]*?\*/"""), "").replace(Regex("""(?<!:)//.*"""), "")
