package ru.tsaplev.app.execution

import ru.tsaplev.app.execution.stackMachine.Location
import java.util.Stack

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

    public fun setVar(identifier: String, value: DataValue) {
        namedStack[identifier] = value;
    }

    public fun getTopNameless(): DataValue? {
        if(unnamedStack.empty())
            return null
        return unnamedStack.pop()
    }

    fun popNameless(): DataValue {
        if(unnamedStack.empty())
            throw IllegalStateException("Execution stack empty")
        return unnamedStack.pop()
    }

    public fun pushNameless(value: DataValue) {
        unnamedStack.push(value)
    }
}
