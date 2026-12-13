package ru.tsaplev.app.compilation

import ru.tsaplev.app.execution.stackMachine.Location

class CompilationTelescope {
    private val scopes = mutableListOf<CompilationTelescopeFrame>(CompilationTelescopeFrame.Main())
    private val varCounts = mutableListOf<Int>()
    private val maxVarCounts = mutableListOf<Int>()

    val maxLocalCount
        get() = maxVarCounts[maxVarCounts.lastIndex]

    private fun lastFunctionIndex(): Int {
        for (i in (0..(scopes.lastIndex)).reversed()) {
            if (scopes[i] is CompilationTelescopeFrame.Function) {
                return i;
            }
        }
        return -1
    }

    fun declareLocalVar(name: String) {
        scopes.last().vars.add(name)
        varCounts[varCounts.lastIndex] += 1

        if (varCounts[varCounts.lastIndex] > maxVarCounts[varCounts.lastIndex]) {
            maxVarCounts[maxVarCounts.lastIndex] = varCounts[varCounts.lastIndex]
        }
    }

    fun enterLocalScope() {
        scopes.add(CompilationTelescopeFrame.LocalScope())
    }

    fun leaveScope() {

        scopes.removeAt(scopes.lastIndex)
    }

    fun enterFunction(parameters: List<String>) {
        varCounts.add(0)
        maxVarCounts.add(0)
        scopes.add(CompilationTelescopeFrame.Function(parameters.toMutableList()))
    }

    fun getLocalVarCount(): Int {
        return varCounts.last()
    }

    fun leaveFunction() {
        varCounts.removeAt(varCounts.lastIndex)
        maxVarCounts.removeAt(maxVarCounts.lastIndex)
        while (scopes.last() !is CompilationTelescopeFrame.Function) {
            scopes.removeAt(scopes.lastIndex)
        }
    }

    fun getVarPosition(name: String): Location {
        val funIdx = lastFunctionIndex()
        if (funIdx == -1) {
            return Location.Global("_".repeat(scopes.size) + name)
        }

        val idx = (scopes[funIdx] as CompilationTelescopeFrame.Function).parameters.indexOf(name)
        if (idx != -1) {
            return Location.Parameter(idx)
        }

        var acc = 0;
        for (j in funIdx..(scopes.lastIndex)) {
            val idx = scopes[j].vars.indexOf(name)
            if (idx != -1) {
                return Location.Local(acc + idx)
            }
            acc += scopes[j].vars.size
        }

        throw IllegalStateException("Var not declared before use!");
    }

    fun inFunction(): Boolean {
        return scopes.any { it is CompilationTelescopeFrame.Function }
    }
}