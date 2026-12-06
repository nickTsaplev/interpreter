package ru.tsaplev.app.execution.stackMachine

sealed interface Location {
    data class Global(val name: String) : Location
    data class Local(val index: Int) : Location
    data class Parameter(val index: Int) : Location
}

sealed class MachineInstruction {
    class READ: MachineInstruction()
    class WRITE: MachineInstruction()
    class LD(val loc: Location): MachineInstruction()
    class ST(val loc: Location): MachineInstruction()
    class OPEN_FRAME(val localCount: Int, val parameterCount: Int): MachineInstruction() {
        init {
            require(localCount >= 0) { "Local count must be non-negative" }
            require(parameterCount >= 0) { "Parameter count must be non-negative" }
        }
    }
    class CONST(val value: Int): MachineInstruction()
    class STRING(val value: String): MachineInstruction()
    class ARRAY(val size: Int): MachineInstruction()
    class ELEM: MachineInstruction()
    class SET: MachineInstruction()
    class LENGTH: MachineInstruction()
    class BINOP(val op: String): MachineInstruction()
    class LABEL(val label: String): MachineInstruction()
    class JMP(val label: String): MachineInstruction()
    class JZ(val label: String): MachineInstruction()
    class JNZ(val label: String): MachineInstruction()

    class SEXP(val name: String, val size: Int): MachineInstruction()

    class PATT(val pattern: String): MachineInstruction()
    class DUP(): MachineInstruction()
    class DROP(): MachineInstruction()
    class SCOPE(): MachineInstruction()
    class ENTER(): MachineInstruction()
    class LEAVE(): MachineInstruction()

    class CALL(val name: String): MachineInstruction()
    class RETURN(): MachineInstruction()

    class MF(): MachineInstruction()
}
