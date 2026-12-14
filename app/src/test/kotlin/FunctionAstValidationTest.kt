package ru.tsaplev.app

import ru.tsaplev.app.JSONToAST.GetJsonToAST
import ru.tsaplev.app.compilation.CompilationVisitor
import ru.tsaplev.app.execution.IntIO
import ru.tsaplev.app.execution.stackMachine.StackMachine
import kotlin.test.*

class FunctionAstValidationTest {
    @Test
    fun malformedDeclarationsCallsReturnsAndBlocksAreRejected() {
        val invalid = listOf(
            """{"decl":null}""",
            """{"decl":{"name":"x"}}""",
            """{"decl":{"name":"","value":{"const":1}}}""",
            """{"decl":{"name":1,"value":{"const":1}}}""",
            """{"decl":{"name":"f","params":{},"body":"skip"}}""",
            """{"decl":{"name":"f","params":[1],"body":"skip"}}""",
            """{"decl":{"name":"f","params":["x","x"],"body":"skip"}}""",
            """{"decl":{"name":"f","params":[""],"body":"skip"}}""",
            """{"decl":{"name":"f","params":[]}}""",
            """{"decl":{"name":"f","body":"skip"}}""",
            """{"decl":{"name":"f","params":[],"body":"skip","value":{"const":1}}}""",
            """{"decl":{"name":"x","value":{"unknown":1}}}""",
            """{"call":{"name":"f"}}""",
            """{"call":{"name":"f","args":{}}}""",
            """{"call":{"name":"","args":[]}}""",
            """{"callStmt":{"name":"f","args":[{"unknown":1}]}}""",
            """{"return":{"unknown":1}}""",
            """{"block":{}}""",
            """{"block":[{"unknown":1}]}""",
            """{"return":null,"call":{"name":"f","args":[]}}""",
            """{"block":[],"decl":{"name":"x","value":{"const":1}}}"""
        )
        for (json in invalid) assertNull(GetJsonToAST().startParse(json), json)
    }

    @Test
    fun compilerRejectsUnknownFunctionsAndReturnOutsideFunction() {
        val invalid = listOf(
            """{"call":{"name":"f","args":[{"const":1}]}}""",
            """{"callStmt":{"name":"f","args":[]}}""",
            """{"return":{"const":1}}"""
        )
        for (json in invalid) {
            val compiler = CompilationVisitor()
            val node = assertNotNull(GetJsonToAST().startParse(json))
            assertFailsWith<IllegalArgumentException>(json) { node.visit(compiler) }
            assertTrue(compiler.instructions.isEmpty(), "Invalid AST emitted instructions: $json")
        }
    }

    @Test
    fun compilerExecutesFunctionsAndReturnsInsideBlocks() {
        val json = """
            {"block":[
                {"decl":{"name":"f","params":["x"],"body":{"block":[
                    {"write":{"var":"x"}},
                    {"return":{"var":"x"}},
                    {"write":{"const":99}}
                ]}}},
                {"callStmt":{"name":"f","args":[{"const":1}]}},
                {"write":{"call":{"name":"f","args":[{"const":7}]}}}
            ]}
        """.trimIndent()
        val compiler = CompilationVisitor()
        assertNotNull(GetJsonToAST().startParse(json)).visit(compiler)
        val values = mutableListOf<Int>()
        val io = object : IntIO {
            override fun read(): Int = error("Unexpected read")
            override fun write(output: Int?) {
                values.add(requireNotNull(output))
            }
        }

        StackMachine().run(compiler.completeInstructions(), io)
        assertEquals(listOf(1, 7, 7), values)
    }
}
