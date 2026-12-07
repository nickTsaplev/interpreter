package ru.tsaplev.app.execution.stackMachine

import ru.tsaplev.app.execution.DataValue
import java.util.Stack

class MachineMemory {
    class MemoryFrame(localCount: Int,
                      parameterCount: Int
    ) {
        val locals = arrayOfNulls<DataValue>(localCount)
        val parameters = arrayOfNulls<DataValue>(parameterCount)
    }

    private val locals
        get() = mem.last().locals
    private val parameters
        get() = mem.last().parameters

    public val unnDepth
        get() = unnamedStack.size

    private val unnamedStack = Stack<DataValue>()
    private val globals = mutableMapOf<String, DataValue>()
    private val mem = mutableListOf<MemoryFrame>()

    public fun openFrame(localCount: Int, parameterCount: Int) {
        mem.add(MemoryFrame(localCount, parameterCount))
    }

    public fun closeFrame() {
        mem.removeLast()
    }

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
        return globals[identifier];
    }

    fun setVar(identifier: String, value: DataValue) {
        globals[identifier] = value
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