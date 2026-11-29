package ru.tsaplev.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.execution.stackMachine.MachineInstruction

private fun parseLocation(field: JsonElement): Location {
    if (field is JsonPrimitive && field.isString) {
        return Location.Global(field.content)
    }

    require(field is JsonObject && field.size == 1) { "Invalid variable location: $field" }
    val (kind, value) = field.entries.single()
    val index = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
    require(index != null && index >= 0) { "Expected a non-negative integer index for $kind" }
    return when (kind) {
        "local" -> Location.Local(index)
        "parameter" -> Location.Parameter(index)
        else -> throw IllegalArgumentException("Unknown variable location: $kind")
    }
}

private fun toCommandWithArg(name: String, field: String): MachineInstruction? {
    return when(name) {
        "JNZ" -> MachineInstruction.JNZ(field)
        "JZ" -> MachineInstruction.JZ(field)
        "JMP" -> MachineInstruction.JMP(field)
        "LABEL" -> MachineInstruction.LABEL(field)
        "BINOP" -> MachineInstruction.BINOP(field)
        "CONST" -> MachineInstruction.CONST(field.toInt())
        "STRING" -> MachineInstruction.STRING(field)
        "ARRAY" -> MachineInstruction.ARRAY(field.toInt())
        else -> null
    }
}

fun JSONToStackInstructions(text: String): List<MachineInstruction> {
    val array: JsonArray = Json.decodeFromString(text)
    val ans = mutableListOf<MachineInstruction>()
    for (command in array) {
        if (command is JsonPrimitive) {
            when (command.content) {
                "READ" -> ans.add(MachineInstruction.READ())
                "WRITE" -> ans.add(MachineInstruction.WRITE())
                "ELEM" -> ans.add(MachineInstruction.ELEM())
                "SET" -> ans.add(MachineInstruction.SET())
                "LENGTH" -> ans.add(MachineInstruction.LENGTH())
                else -> throw IllegalArgumentException("Unknown stack instruction: ${command.content}")
            }
        } else if (command is JsonObject) {
            require(command.size == 1) { "Expected one stack instruction per object" }
            val (key, field) = command.entries.single()
            val instruction = when (key) {
                "LD" -> MachineInstruction.LD(parseLocation(field))
                "ST" -> MachineInstruction.ST(parseLocation(field))
                else -> toCommandWithArg(key, field.jsonPrimitive.content)
                    ?: throw IllegalArgumentException("Unknown stack instruction: $key")
            }
            ans.add(instruction)
        } else {
            throw IllegalArgumentException("Invalid stack instruction: $command")
        }
    }
    return ans
}
