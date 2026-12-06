package ru.tsaplev.app.execution

import ru.tsaplev.app.execution.stackMachine.Location
import java.util.Stack
import ru.tsaplev.app.ASTreeNodes.ASTFuncDecl

public class ExecutionFrame internal constructor(
    private val name: String?,
    localCount: Int,
    parameterCount: Int
) {
    public constructor(name: String? = null) : this(name, 0, 0)

    private val unnamedStack = Stack<DataValue>()
    private val namedStack = mutableMapOf<String, DataValue>()
    private val locals = arrayOfNulls<DataValue>(localCount)
    private val parameters = arrayOfNulls<DataValue>(parameterCount)

    public val operandCount: Int
        get() = unnamedStack.size

    public fun loadVariable(loc: Location): DataValue = when (loc) {
        is Location.Global -> getVar(loc.name)
            ?: throw IllegalArgumentException("Variable ${loc.name} not found")
        is Location.Local -> readSlot(locals, loc.index, "Local variable")
        is Location.Parameter -> readSlot(parameters, loc.index, "Parameter")
    }

    public fun storeVariable(loc: Location, value: DataValue) {
        when (loc) {
            is Location.Global -> setVar(loc.name, value)
            is Location.Local -> writeSlot(locals, loc.index, "Local variable", value)
            is Location.Parameter -> writeSlot(parameters, loc.index, "Parameter", value)
        }
    }

    private fun readSlot(slots: Array<DataValue?>, index: Int, kind: String): DataValue {
        requireSlotIndex(slots, index, kind)
        return slots[index] ?: throw IllegalStateException("$kind $index is not initialized")
    }

    private fun writeSlot(slots: Array<DataValue?>, index: Int, kind: String, value: DataValue) {
        requireSlotIndex(slots, index, kind)
        slots[index] = value
    }

    private fun requireSlotIndex(slots: Array<DataValue?>, index: Int, kind: String) {
        require(index in slots.indices) { "$kind index $index is out of bounds for size ${slots.size}" }
    }

    public fun getVar(identifier: String): DataValue? {
        return namedStack[identifier];
    }

    fun setVar(identifier: String, value: DataValue) {
        namedStack[identifier] = value
    }

    fun declareVar(identifier: String, initialValue: DataValue) {
        check(!hasVar(identifier)) { "Variable already declared in this scope: $identifier" }
        namedStack[identifier] = initialValue
    }

    fun hasVar(identifier: String): Boolean {
        return namedStack.keys.contains(identifier)
    }

    internal fun bind(values: Map<String, DataValue>): Map<String, DataValue?> {
        val previous = values.keys.associateWith { namedStack[it] }
        namedStack.putAll(values)
        return previous
    }

    internal fun restore(previous: Map<String, DataValue?>) {
        previous.forEach { (name, value) ->
            if (value == null) namedStack.remove(name)
            else namedStack[name] = value
        }
    }

    fun getTopNameless(): DataValue? {
        if(unnamedStack.empty())
            return null
        return unnamedStack.pop()
    }

    fun popNameless(): DataValue {
        if(unnamedStack.empty())
            throw IllegalStateException("Execution stack empty")
        return unnamedStack.pop()
    }

    fun pushNameless(value: DataValue) {
        unnamedStack.push(value)
    }
}
