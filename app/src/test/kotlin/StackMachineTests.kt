import kotlinx.serialization.json.Json
import ru.tsaplev.app.JSONToAST.GetJsonToAST
import ru.tsaplev.app.JSONToStackInstructions
import ru.tsaplev.app.StackInstructionsToJSON
import ru.tsaplev.app.ASTreeNodes.ASTAssign
import ru.tsaplev.app.ASTreeNodes.ASTVarDecl
import ru.tsaplev.app.ASTreeNodes.ASTBinOP
import ru.tsaplev.app.ASTreeNodes.ASTConst
import ru.tsaplev.app.ASTreeNodes.ASTDo
import ru.tsaplev.app.ASTreeNodes.ASTFuncCall
import ru.tsaplev.app.ASTreeNodes.ASTIf
import ru.tsaplev.app.ASTreeNodes.ASTSeq
import ru.tsaplev.app.ASTreeNodes.ASTSkip
import ru.tsaplev.app.ASTreeNodes.ASTVar
import ru.tsaplev.app.ASTreeNodes.ASTWhile
import ru.tsaplev.app.TestIntIO
import ru.tsaplev.app.compilation.CompilationVisitor
import ru.tsaplev.app.execution.DataValue
import ru.tsaplev.app.execution.ExecutionFrame
import ru.tsaplev.app.execution.ExecutionVisitor
import ru.tsaplev.app.execution.IntIO
import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.execution.stackMachine.MachineInstruction
import ru.tsaplev.app.execution.stackMachine.StackMachine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

private class StackIOMock(private val input: List<Int>) : IntIO {
    val output = mutableListOf<Int>()
    private var index = 0

    override fun read(): Int = input[index++]

    override fun write(output: Int?) {
        this.output.add(requireNotNull(output))
    }
}

class StackMachineTests {
    @Test
    fun executesFirstInstructionAndKeepsOperandOrder() {
        val io = StackIOMock(listOf())
        val instructions = listOf(
            MachineInstruction.CONST(7),
            MachineInstruction.CONST(2),
            MachineInstruction.BINOP("-"),
            MachineInstruction.WRITE()
        )

        StackMachine().run(instructions, io)

        assertEquals(listOf<Int?>(5), io.output)
    }

    @Test
    fun readsAndWritesJsonCommands() {
        val io = StackIOMock(listOf(13))
        StackMachine().run(JSONToStackInstructions("""["READ", "WRITE"]"""), io)

        assertEquals(listOf<Int?>(13), io.output)
        assertFailsWith<IllegalArgumentException> {
            JSONToStackInstructions("""["UNKNOWN"]""")
        }
    }

    @Test
    fun variableLocationsRoundTripThroughJson() {
        val json = """
            [
              {"LD": "x"}, {"LD": {"local": 0}}, {"LD": {"parameter": 0}},
              {"ST": "x"}, {"ST": {"local": 0}}, {"ST": {"parameter": 0}}
            ]
        """.trimIndent()
        val instructions = JSONToStackInstructions(json)
        val locations = listOf(Location.Global("x"), Location.Local(0), Location.Parameter(0))

        assertEquals(locations, instructions.filterIsInstance<MachineInstruction.LD>().map { it.loc })
        assertEquals(locations, instructions.filterIsInstance<MachineInstruction.ST>().map { it.loc })
        assertEquals(Json.parseToJsonElement(json), StackInstructionsToJSON(instructions))
    }

    @Test
    fun frameStoresLocalsAndParametersSeparately() {
        val frame = ExecutionFrame("f", localCount = 1, parameterCount = 1)
        val local = Location.Local(0)
        val parameter = Location.Parameter(0)
        val ten = DataValue.IntValue(10)
        val twenty = DataValue.IntValue(20)

        frame.storeVariable(local, ten)
        frame.storeVariable(parameter, twenty)

        assertEquals(ten, frame.loadVariable(local))
        assertEquals(twenty, frame.loadVariable(parameter))
    }

    @Test
    fun frameDistinguishesUninitializedAndOutOfBoundsSlots() {
        val frame = ExecutionFrame("f", localCount = 1, parameterCount = 1)

        val uninitialized = assertFailsWith<IllegalStateException> {
            frame.loadVariable(Location.Local(0))
        }
        assertEquals("Local variable 0 is not initialized", uninitialized.message)

        val missingParameter = Location.Parameter(1)
        val invalidRead = assertFailsWith<IllegalArgumentException> {
            frame.loadVariable(missingParameter)
        }
        val invalidWrite = assertFailsWith<IllegalArgumentException> {
            frame.storeVariable(missingParameter, DataValue.IntValue(10))
        }
        assertEquals("Parameter index 1 is out of bounds for size 1", invalidRead.message)
        assertEquals(invalidRead.message, invalidWrite.message)
    }

    @Test
    fun openFrameAllocatesLocalsAndMovesArgumentsInOrder() {
        val json = """
            [
              {"CONST": 11}, {"ST": "x"},
              {"CONST": 100}, {"CONST": 7}, {"CONST": 2},
              {"OPEN_FRAME": {"locals": 1, "parameters": 2}},
              {"LD": {"parameter": 0}}, {"LD": {"parameter": 1}}, {"BINOP": "-"},
              {"ST": {"local": 0}}, {"LD": {"local": 0}}, "WRITE",
              {"LD": "x"}, "WRITE", "WRITE"
            ]
        """.trimIndent()
        val instructions = JSONToStackInstructions(json)
        val io = StackIOMock(listOf())

        StackMachine().run(instructions, io)

        assertEquals(listOf(5, 11, 100), io.output)
        assertEquals(Json.parseToJsonElement(json), StackInstructionsToJSON(instructions))
    }

    @Test
    fun openFrameRejectsMissingArgumentsBeforePopping() {
        val machine = StackMachine()
        val io = StackIOMock(listOf())
        val instructions = listOf(MachineInstruction.CONST(7), MachineInstruction.OPEN_FRAME(0, 2))

        assertFailsWith<IllegalStateException> { machine.run(instructions, io) }
        machine.run(listOf(MachineInstruction.WRITE()), io)

        assertEquals(listOf(7), io.output)
    }

    @Test
    fun compiledProgramMatchesAstInterpreter() {
        val text = """
            {
              "seq": {
                "left": { "read": "x" },
                "right": {
                  "write": {
                    "binop": "*",
                    "left": { "var": "x" },
                    "right": { "const": 3 }
                  }
                }
              }
            }
        """.trimIndent()
        val ast = ASTSeq(ASTVarDecl("x", ASTConst(DataValue.IntValue(0))),
            assertNotNull(GetJsonToAST().startParse(text)))
        assertNotNull(ast)

        val directIO = TestIntIO(listOf(4))
        ast.visit(ExecutionVisitor(directIO))

        val compiler = CompilationVisitor()
        ast.visit(compiler)
        val instructions = JSONToStackInstructions(StackInstructionsToJSON(compiler.instructions).toString())
        val compiledIO = StackIOMock(listOf(4))
        StackMachine().run(instructions, compiledIO)

        assertEquals(directIO.output, compiledIO.output)
    }

    @Test
    fun consecutiveConditionsHaveDistinctLabels() {
        val ast = ASTSeq(
            ASTIf(ASTConst(DataValue.IntValue(0)), ASTSkip(), ASTFuncCall("write", ASTConst(DataValue.IntValue(1)))),
            ASTIf(ASTConst(DataValue.IntValue(0)), ASTSkip(), ASTFuncCall("write", ASTConst(DataValue.IntValue(2))))
        )
        val compiler = CompilationVisitor()
        ast.visit(compiler)
        val labels = compiler.instructions.filterIsInstance<MachineInstruction.LABEL>().map { it.label }

        assertEquals(labels.size, labels.toSet().size)

        val io = StackIOMock(listOf())
        StackMachine().run(compiler.instructions, io)
        assertEquals(listOf<Int?>(1, 2), io.output)
    }

    @Test
    fun compiledWhileAndDoLoopsRun() {
        val ast = ASTSeq(
            ASTAssign("i", ASTConst(DataValue.IntValue(0))),
            ASTSeq(
                ASTWhile(
                    ASTBinOP("<", ASTVar("i"), ASTConst(DataValue.IntValue(3))),
                    ASTAssign("i", ASTBinOP("+", ASTVar("i"), ASTConst(DataValue.IntValue(1))))
                ),
                ASTDo(ASTFuncCall("write", ASTVar("i")), ASTConst(DataValue.IntValue(0)))
            )
        )
        val compiler = CompilationVisitor()
        ast.visit(compiler)
        val io = StackIOMock(listOf())

        StackMachine().run(compiler.instructions, io)

        assertEquals(listOf<Int?>(3), io.output)
    }
}
