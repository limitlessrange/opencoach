package dev.opencoach.core.architecture

import com.tngtech.archunit.core.domain.JavaClasses

/** The dependencies between the direct subpackages of one root package, and which of them are part of a cycle. */
object PackageCycles {

    /** Per subpackage of [root] (`coach`, `food`, ...) the other subpackages its classes use, read from the bytecode. */
    fun dependencies(classes: JavaClasses, root: String): Map<String, Set<String>> {
        fun slice(packageName: String): String? =
            packageName.takeIf { it.startsWith("$root.") }?.removePrefix("$root.")?.substringBefore('.')

        val edges = sortedMapOf<String, MutableSet<String>>()
        for (type in classes) {
            val from = slice(type.packageName) ?: continue
            val targets = edges.getOrPut(from) { sortedSetOf() }
            type.directDependenciesFromSelf.mapNotNullTo(targets) { slice(it.targetClass.baseComponentType.packageName) }
            targets -= from
        }
        return edges
    }

    /** Every dependency `a -> b` for which `b` also leads back to `a`, directly or through other packages. */
    fun cyclic(dependencies: Map<String, Set<String>>): Set<String> {
        val reachable = dependencies.keys.associateWith { reachableFrom(it, dependencies) }
        return dependencies.flatMap { (from, targets) ->
            targets.filter { to -> from in reachable[to].orEmpty() }.map { to -> "$from -> $to" }
        }.toSortedSet()
    }

    private fun reachableFrom(start: String, dependencies: Map<String, Set<String>>): Set<String> {
        val seen = mutableSetOf<String>()
        val open = ArrayDeque(dependencies[start].orEmpty())
        while (open.isNotEmpty()) {
            val next = open.removeFirst()
            if (seen.add(next)) open += dependencies[next].orEmpty()
        }
        return seen
    }
}
