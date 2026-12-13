package ru.tsaplev.app

import ru.tsaplev.app.JSONToAST.GetJsonToAST
import ru.tsaplev.app.compilation.CompilationVisitor
import ru.tsaplev.app.execution.ExecutionVisitor
import ru.tsaplev.app.execution.StandardDataIO
import ru.tsaplev.app.compilation.optimize
import ru.tsaplev.app.execution.stackMachine.StackMachine
import ru.tsaplev.app.translation.StackInstructionsTranslator
import java.io.File

fun main(args: Array<String>) {
    var optimize = false
    val mode = when {
        args.size == 3 && args[0] == "translate" -> "translate"
        args.size == 1 -> "ast"
        args.size == 2 && (args[0] == "ast" || args[0] == "stack" || args[0] == "run") -> args[0]
        args.size == 3 && (args[0] == "compile") -> args[0]
        args.size == 3 && (args[0] == "run") -> {
            optimize = (args[1] == "optimize")
            "run"
        }
        args.size == 4 && (args[0] == "compile" || args[0] == "run") -> {
            optimize = (args[1] == "optimize")
            args[0]
        }
        else -> {
            System.err.println("""
                Usage: interpreter <program.json|program.in>
                       interpreter ast <program>
                       interpreter stack <stack.json>
                       interpreter run [optimize] <program>
                       interpreter compile [optimize] <program> <stack.json>
                       interpreter translate <stack.json> <program.s>
            """.trimIndent())
            return
        }
    }
    val inputPath = if (args.size == 1) args[0] else if (args.size == 4) args[2] else args[1]

    if (mode == "translate") {
        val instructions = JSONToStackInstructions(File(inputPath).readText(Charsets.UTF_8))
        File(args[2]).writeText(StackInstructionsTranslator().translate(instructions))
        return
    }

    if (mode == "ast") {
        val text = File(inputPath).readText(Charsets.UTF_8)
        val ast = GetJsonToAST().startParse(text)

        if (ast == null) {
            print("Error: faulty JSON")
            return
        }
        try {
            ast.visit(ExecutionVisitor())
        } catch(e : IllegalStateException) {
            print("State error while running: ${e.message}")
        } catch(e : IllegalArgumentException) {
            print("Argument error while running: ${e.message}")
        }
    }

    if (mode == "stack") {
        val text = File(inputPath).readText(Charsets.UTF_8)

        val commandList = try {
            JSONToStackInstructions(text)
        } catch (e: IllegalArgumentException) {
            print("Argument error while parsing JSON: ${e.message}")
            return
        }

        val machine = StackMachine()
        try {
            machine.run(commandList, StandardDataIO())
        } catch (e: IllegalStateException) {
            print("State error while running: ${e.message}")
        } catch (e: IllegalArgumentException) {
            print("Argument error while running: ${e.message}")
        }
    }

    if (mode == "compile") {
        val text = File(inputPath).readText(Charsets.UTF_8)
        val ast = GetJsonToAST().startParse(text)

        if (ast == null) {
            print("Error: faulty JSON")
            return
        }

        val visitor = CompilationVisitor()
        try {
            ast.visit(visitor)
        } catch (e: IllegalArgumentException) {
            print("Argument error while compiling: ${e.message}")
            return
        }

        val instructions = if (optimize) optimize(visitor.completeInstructions()) else visitor.completeInstructions()

        val outputFileName = if (args.size == 3) args[2] else args[3]

        File(outputFileName).writeText(StackInstructionsToJSON(instructions).toString())
    }

    if (mode == "run") {
        val text = File(inputPath).readText(Charsets.UTF_8)
        val ast = GetJsonToAST().startParse(text)

        if (ast == null) {
            print("Error: faulty JSON")
            return
        }

        val visitor = CompilationVisitor()
        try {
            ast.visit(visitor)
        } catch (e: IllegalArgumentException) {
            print("Argument error while compiling: ${e.message}")
            return
        }

        val instructions = if (optimize) optimize(visitor.completeInstructions()) else visitor.completeInstructions()

        val machine = StackMachine()
        try {
            machine.run(instructions, StandardDataIO())
        } catch (e: IllegalStateException) {
            print("State error while running: ${e.message}")
        } catch (e: IllegalArgumentException) {
            print("Argument error while running: ${e.message}")
        }
    }
}
