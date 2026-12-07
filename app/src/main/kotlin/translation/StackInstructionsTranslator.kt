package ru.tsaplev.app.translation

import ru.tsaplev.app.execution.stackMachine.MachineInstruction

class StackInstructionsTranslator {
    fun translate(instructions: List<MachineInstruction>): String =
        buildString {
            instructions.forEach {
                when (it) {
                    is MachineInstruction.LABEL -> {
                        append(".{${it.label}:\n")
                    }


                    is MachineInstruction.RETURN -> {} // Unsupported
                    is MachineInstruction.JNZ -> {

                    }
                    else -> {}
                }
            }
        }
}