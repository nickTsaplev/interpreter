package ru.tsaplev.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.execution.stackMachine.MachineInstruction

private fun JsonElement.jsonIntOrNull(): Int? =
    (this as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

private fun parseLocation(field: JsonElement): Location {
    if (field is JsonPrimitive && field.isString) {
        return Location.Global(field.content)
    }

    require(field is JsonObject && field.size == 1) { "Invalid variable location: $field" }
    val (kind, value) = field.entries.single()
    val index = value.jsonIntOrNull()
    require(index != null && index >= 0) { "Expected a non-negative integer index for $kind" }
    return when (kind) {
        "local" -> Location.Local(index)
        "parameter" -> Location.Parameter(index)
        else -> throw IllegalArgumentException("Unknown variable location: $kind")
    }
}

private fun parseOpenFrame(field: JsonElement): MachineInstruction.OPEN_FRAME {
    require(field is JsonObject && field.keys == setOf("locals", "parameters")) {
        "OPEN_FRAME requires locals and parameters counts"
    }
    val localCount = field.getValue("locals").jsonIntOrNull()
    val parameterCount = field.getValue("parameters").jsonIntOrNull()
    require(localCount != null && parameterCount != null) { "OPEN_FRAME counts must be integers" }
    return MachineInstruction.OPEN_FRAME(localCount, parameterCount)
}

private fun toCommandWithArg(name: String, field: String): MachineInstruction? {
    return when(name) {
        "JNZ" -> MachineInstruction.JNZ(field)
        "JZ" -> MachineInstruction.JZ(field)
        "JMP" -> MachineInstruction.JMP(field)
        "LABEL" -> MachineInstruction.LABEL(field)
        "CALL" -> MachineInstruction.CALL(field)
        "BINOP" -> MachineInstruction.BINOP(field)
        "CONST" -> MachineInstruction.CONST(field.toInt())
        "STRING" -> MachineInstruction.STRING(field)
        "ARRAY" -> MachineInstruction.ARRAY(field.toInt())
        "CALL" -> MachineInstruction.CALL(field)
        "PATT" -> MachineInstruction.PATT(field)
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
                "DROP" -> ans.add(MachineInstruction.DROP())
                "DUP" -> ans.add(MachineInstruction.DUP())
                "RETURN" -> ans.add(MachineInstruction.RETURN())
                "SCOPE" -> ans.add(MachineInstruction.SCOPE())
                "ENTER" -> ans.add(MachineInstruction.ENTER())
                "LEAVE" -> ans.add(MachineInstruction.LEAVE())
                "MF" -> ans.add(MachineInstruction.MF())
                "RETURN" -> ans.add(MachineInstruction.RETURN())

                else -> throw IllegalArgumentException("Unknown stack instruction: ${command.content}")
            }
        } else if (command is JsonObject) {
            require(command.size == 1) { "Expected one stack instruction per object" }
            val (key, field) = command.entries.single()
            when(key)  {
                "LD" -> ans.add(MachineInstruction.LD(parseLocation(field)))
                "ST" -> ans.add(MachineInstruction.ST(parseLocation(field)))
                "OPEN_FRAME" -> ans.add(parseOpenFrame(field))
                "SEXP" -> {
                    val field = command[key]?.jsonArray ?: throw IllegalArgumentException("Missing argument for $key")
                    ans.add(
                        MachineInstruction.SEXP(
                            field[0].jsonPrimitive.content,
                            field[1].jsonPrimitive.content.toInt()
                        )
                    )
                }
                "PATT" -> {
                    val field = command[key]
                    if (field is JsonPrimitive) {
                        ans.add(toCommandWithArg(key, field.content) ?:
                            throw IllegalArgumentException("Unknown stack instruction: $key"))
                    } else {
                        val name = field?.jsonObject["tag"]?.jsonObject["name"]?.jsonPrimitive?.content
                        val len = field?.jsonObject["tag"]?.jsonObject["length"]?.jsonPrimitive?.content
                        ans.add(MachineInstruction.PATT("Tag ${name} ${len}"))
                    }

                }
                else -> {
                    val field = command[key]?.jsonPrimitive?.content
                        ?: throw IllegalArgumentException("Missing argument for $key")
                    ans.add(
                        toCommandWithArg(key, field)
                            ?: throw IllegalArgumentException("Unknown stack instruction: $key")
                    )
                }
            }
        } else {
            throw IllegalArgumentException("Invalid stack instruction: $command")
        }
    }
    return ans
}
