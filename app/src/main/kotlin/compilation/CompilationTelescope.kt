package ru.tsaplev.app.compilation

import ru.tsaplev.app.execution.stackMachine.Location

class CompilationTelescope {
    private val scopes = mutableListOf<CompilationTelescopeFrame>(CompilationTelescopeFrame.Main())
    private val maxVarCounts = mutableListOf<Int>()

    val maxLocalCount
        get() = maxVarCounts.last()

    private fun lastFunctionIndex() = scopes.indexOfLast { it is CompilationTelescopeFrame.Function }

    fun declareVariable(name: String) {
        scopes.last().vars.add(name)
        val function = lastFunctionIndex()
        if (function >= 0) {
            val localCount = (function..scopes.lastIndex).sumOf { scopes[it].vars.size }
            val frame = maxVarCounts.lastIndex
            maxVarCounts[frame] = maxOf(maxVarCounts[frame], localCount)
        }
    }

    fun enterLocalScope() {
        scopes.add(CompilationTelescopeFrame.LocalScope())
    }

    fun leaveScope() {
        scopes.removeLast()
    }

    fun enterFunction(parameters: List<String>) {
        maxVarCounts.add(0)
        scopes.add(CompilationTelescopeFrame.Function(parameters))
    }

    fun leaveFunction() {
        maxVarCounts.removeLast()
        scopes.removeLast()
    }

    fun getVarPosition(name: String): Location {
        val function = lastFunctionIndex()
        if (function >= 0) {
            for (scope in scopes.lastIndex downTo function) {
                val index = scopes[scope].vars.indexOf(name)
                if (index >= 0) {
                    val offset = (function until scope).sumOf { scopes[it].vars.size }
                    return Location.Local(offset + index)
                }
            }
            val parameter = (scopes[function] as CompilationTelescopeFrame.Function).parameters.indexOf(name)
            if (parameter >= 0) return Location.Parameter(parameter)
        }

        val firstFunction = scopes.indexOfFirst { it is CompilationTelescopeFrame.Function }
        val topLevel = if (firstFunction < 0) scopes.lastIndex else firstFunction - 1
        for (scope in topLevel downTo 0) {
            if (name in scopes[scope].vars) return Location.Global("_".repeat(scope) + name)
        }
        return Location.Global(name)
    }

    fun inFunction(): Boolean = maxVarCounts.isNotEmpty()
}
