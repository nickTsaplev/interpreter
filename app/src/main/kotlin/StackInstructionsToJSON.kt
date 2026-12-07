package ru.tsaplev.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.execution.stackMachine.MachineInstruction
import kotlin.collections.mapOf

private fun Location.toJson(): JsonElement = when (this) {
    is Location.Global -> JsonPrimitive(name)
    is Location.Local -> JsonObject(mapOf("local" to JsonPrimitive(index)))
    is Location.Parameter -> JsonObject(mapOf("parameter" to JsonPrimitive(index)))
}

fun StackInstructionsToJSON(instructions: List<MachineInstruction>) = JsonArray(instructions.map {
    when(it) {
        is MachineInstruction.BINOP -> Json.encodeToJsonElement(mapOf("BINOP" to it.op))
        is MachineInstruction.CONST -> Json.encodeToJsonElement(mapOf("CONST" to it.value))
        is MachineInstruction.STRING -> Json.encodeToJsonElement(mapOf("STRING" to it.value))
        is MachineInstruction.ARRAY -> Json.encodeToJsonElement(mapOf("ARRAY" to it.size))
        is MachineInstruction.ELEM -> Json.encodeToJsonElement("ELEM")
        is MachineInstruction.SET -> Json.encodeToJsonElement("SET")
        is MachineInstruction.LENGTH -> Json.encodeToJsonElement("LENGTH")
        is MachineInstruction.JMP -> Json.encodeToJsonElement(mapOf("JMP" to it.label))
        is MachineInstruction.JNZ -> Json.encodeToJsonElement(mapOf("JNZ" to it.label))
        is MachineInstruction.JZ -> Json.encodeToJsonElement(mapOf("JZ" to it.label))
        is MachineInstruction.LABEL -> Json.encodeToJsonElement(mapOf("LABEL" to it.label))
        is MachineInstruction.LD -> JsonObject(mapOf("LD" to it.loc.toJson()))
        is MachineInstruction.OPEN_FRAME -> Json.encodeToJsonElement(
            mapOf("OPEN_FRAME" to mapOf("locals" to it.localCount, "parameters" to it.parameterCount))
        )
        is MachineInstruction.READ -> Json.encodeToJsonElement("READ")
        is MachineInstruction.ST -> JsonObject(mapOf("ST" to it.loc.toJson()))
        is MachineInstruction.WRITE -> Json.encodeToJsonElement("WRITE")
        is MachineInstruction.DROP -> Json.encodeToJsonElement("DROP")
        is MachineInstruction.DUP -> Json.encodeToJsonElement("DUP")
        is MachineInstruction.SCOPE -> Json.encodeToJsonElement("SCOPE")
        is MachineInstruction.ENTER -> Json.encodeToJsonElement("ENTER")
        is MachineInstruction.LEAVE -> Json.encodeToJsonElement("LEAVE")
        is MachineInstruction.MF -> Json.encodeToJsonElement("MF")

        is MachineInstruction.PATT -> Json.encodeToJsonElement(mapOf("PATT" to it.pattern))

        is MachineInstruction.SEXP -> JsonObject(mapOf(
            "SEXP" to JsonArray(listOf(JsonPrimitive(it.name), JsonPrimitive(it.size)))
        ))

        is MachineInstruction.CALL -> Json.encodeToJsonElement(mapOf("CALL" to it.name))
        is MachineInstruction.RETURN -> Json.encodeToJsonElement("RETURN")
    }
})
