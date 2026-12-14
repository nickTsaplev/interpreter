package ru.tsaplev.app.execution.stackMachine

import ru.tsaplev.app.execution.DataValue
import ru.tsaplev.app.execution.DataIO
import ru.tsaplev.app.execution.ExecutionStack
import ru.tsaplev.app.execution.IntIO
import ru.tsaplev.app.execution.binaryOperationOverloaded
import ru.tsaplev.app.execution.toLanguageBoolean
import ru.tsaplev.app.execution.ExecutionFrame

class StackMachine {
    private val mem = MachineMemory()
    private val returnStack = mutableListOf<Int>()
    private var labelTable = mapOf<String, Int>()

    private fun findLabel(commands: List<MachineInstruction>, label: String): Int {
        return labelTable[label] ?: throw IllegalArgumentException("$label not found")
    }

    private fun createLabelTable(commands: List<MachineInstruction>) {
        val newLabels = mutableMapOf<String, Int>()
        commands.forEachIndexed { index, instruction ->
            if (instruction is MachineInstruction.LABEL)
                newLabels[instruction.label] = index
        }
        labelTable = newLabels
    }

    fun run(commands: List<MachineInstruction>, io: IntIO) = run(commands, object : DataIO {
        override fun write(output: DataValue?, end: String) {
            io.write((output as? DataValue.IntValue)?.value)
        }

        override fun read(): DataValue = DataValue.IntValue(io.read())
    })

    fun run(commands: List<MachineInstruction>, io: DataIO) {
        var pc = 0
        var currentFrame = mem

        createLabelTable(commands)

        while (pc < commands.size) {
            val command = commands[pc++]
            when(command) {
                is MachineInstruction.READ -> mem.pushNameless(io.read())
                is MachineInstruction.BINOP -> {
                    val right = mem.popNameless()
                    val left = mem.popNameless()

                    mem.pushNameless((binaryOperationOverloaded(command.op, left, right)))
                }
                is MachineInstruction.CONST -> mem.pushNameless(DataValue.IntValue(command.value))
                is MachineInstruction.STRING -> mem.pushNameless(DataValue.StringValue(command.value))
                is MachineInstruction.ARRAY -> {
                    val elements = MutableList(command.size) { mem.popNameless() }
                    mem.pushNameless(DataValue.ArrayValue(elements.reversed().toMutableList()))
                }
                is MachineInstruction.SEXP -> {
                    val elements = MutableList(command.size) { mem.popNameless() }
                    mem.pushNameless(DataValue.SExpressionValue(command.name,elements.reversed().toMutableList()))
                }
                is MachineInstruction.ELEM -> {
                    val index = (mem.popNameless() as? DataValue.IntValue)?.value
                        ?: throw IllegalArgumentException("Array index is not an integer")
                    val array = mem.popNameless()

                    when(array) {
                        is DataValue.StringValue -> mem.pushNameless(DataValue.IntValue(array.value[index].code))
                        is DataValue.ArrayValue -> mem.pushNameless(array.elems[index])
                        is DataValue.SExpressionValue -> mem.pushNameless(array.elems[index])
                        else -> throw IllegalStateException("Indexed value is not an array/string/S-expression")
                    }
                }
                is MachineInstruction.SET -> {
                    val source = mem.popNameless()
                    val index = (mem.popNameless() as? DataValue.IntValue)?.value
                        ?: throw IllegalArgumentException("Array index is not an integer")
                    val destination = mem.popNameless()

                    when(destination) {
                        is DataValue.StringValue -> {
                            val charValue = (source as? DataValue.IntValue) ?: throw IllegalStateException("string element must be char")
                            destination.value = destination.value.replaceRange(index, index + 1, charValue.value.toChar().toString())
                        }
                        is DataValue.ArrayValue -> destination.elems[index] = source
                        is DataValue.SExpressionValue -> destination.elems[index] = source
                        else -> throw IllegalStateException("Set destination is not an array/string/S-expression")
                    }
                }
                is MachineInstruction.LENGTH -> {
                    val length = when (val value = mem.popNameless()) {
                        is DataValue.ArrayValue -> value.elems.size
                        is DataValue.StringValue -> value.value.length
                        is DataValue.SExpressionValue -> value.elems.size
                        is DataValue.IntValue -> throw IllegalArgumentException("length is only defined for arrays, strings and S-expressions")
                    }
                    mem.pushNameless(DataValue.IntValue(length))
                }
                is MachineInstruction.JMP -> pc = findLabel(commands, command.label)

                is MachineInstruction.CALL -> {
                    returnStack.add(pc)
                    pc = findLabel(commands, command.name)
                }

                is MachineInstruction.RETURN -> {
                    pc = returnStack.removeLast()
                }

                is MachineInstruction.JNZ -> {
                    val zero = mem.popNameless()
                    if (zero !is DataValue.IntValue)
                        throw IllegalArgumentException("Condition produced not int")
                    if (zero.value != 0) {
                        pc = findLabel(commands, command.label)
                    }
                }
                is MachineInstruction.JZ -> {
                    val zero = mem.popNameless()
                    if (zero !is DataValue.IntValue)
                        throw IllegalArgumentException("Condition produced not int")
                    if (zero.value == 0) {
                        pc = findLabel(commands, command.label)
                    }
                }
                is MachineInstruction.LABEL -> {}
                is MachineInstruction.OPEN_FRAME -> {
                    val parameterCount = command.parameterCount
                    check(mem.unnDepth >= parameterCount) { "Not enough arguments for frame" }
                    mem.openFrame(command.localCount, command.parameterCount)
                    for (index in (0 until parameterCount).reversed()) {
                        mem.storeVariable(Location.Parameter(index), mem.popNameless())
                    }
                }
                is MachineInstruction.LD -> {
                    val frame = if (command.loc is Location.Global) mem else currentFrame
                    mem.pushNameless(frame.loadVariable(command.loc))
                }
                is MachineInstruction.ST -> {
                    val frame = if (command.loc is Location.Global) mem else currentFrame
                    frame.storeVariable(command.loc, mem.popNameless())
                }
                is MachineInstruction.WRITE -> io.write(mem.popNameless())

                is MachineInstruction.DUP -> {
                    val top = mem.popNameless()
                    mem.pushNameless(top)
                    mem.pushNameless(top)
                }

                is MachineInstruction.DROP -> mem.popNameless()

                is MachineInstruction.SCOPE -> {
                    //mem.start("match_outer")
                }

                is MachineInstruction.ENTER -> {
                    //mem.start("match_inner")

                }

                is MachineInstruction.LEAVE -> {
                    mem.closeFrame()
                }



                is MachineInstruction.PATT -> {
                    val value = mem.popNameless()
                    val ans = when(command.pattern) {
                        "int" -> (value is DataValue.IntValue).toLanguageBoolean()
                        "string" -> (value is DataValue.StringValue).toLanguageBoolean()
                        "array" -> (value is DataValue.ArrayValue).toLanguageBoolean()
                        "sexp" -> (value is DataValue.SExpressionValue).toLanguageBoolean()
                        else -> {
                            val args = command.pattern.split(' ')
                            (value is DataValue.SExpressionValue
                                    && value.name == args[1]
                                    && value.elems.size == args[2].toInt()).toLanguageBoolean()
                        }
                    }
                    mem.pushNameless(ans)
                }

                is MachineInstruction.MF -> {
                    throw IllegalArgumentException("Match failed")
                }
            }
        }
    }
}
