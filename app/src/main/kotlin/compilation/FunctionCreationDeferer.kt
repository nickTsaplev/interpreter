package ru.tsaplev.app.compilation

import ru.tsaplev.app.execution.stackMachine.MachineInstruction


class FunctionCreationDeferer {
    private val instr: MutableList<MachineInstruction> = mutableListOf()

    private val stash: MutableList<MutableList<MachineInstruction>> = mutableListOf()

    fun storeInstructions(instructions: MutableList<MachineInstruction>) {
        stash.add(instructions)
    }

    fun popInstructions(): MutableList<MachineInstruction> {
        val tmp = stash.last()
        stash.removeAt(stash.lastIndex)
        return tmp
    }

    fun deferFunctionCreation(body: MutableList<MachineInstruction>) {
        instr.addAll(body)
    }

    fun defineFunctions(): MutableList<MachineInstruction> {
        return instr
    }
}