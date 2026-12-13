import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import ru.tsaplev.app.ASTNode
import ru.tsaplev.app.ASTreeNodes.ASTBinOP
import ru.tsaplev.app.ASTreeNodes.ASTBlock
import ru.tsaplev.app.ASTreeNodes.ASTConst
import ru.tsaplev.app.ASTreeNodes.ASTFuncCall
import ru.tsaplev.app.ASTreeNodes.ASTFuncDecl
import ru.tsaplev.app.ASTreeNodes.ASTReturn
import ru.tsaplev.app.ASTreeNodes.ASTSExp
import ru.tsaplev.app.ASTreeNodes.ASTScope
import ru.tsaplev.app.ASTreeNodes.ASTSwitch
import ru.tsaplev.app.ASTreeNodes.ASTVar
import ru.tsaplev.app.ASTreeNodes.MatchPattern
import ru.tsaplev.app.JSONToAST.GetJsonToAST
import ru.tsaplev.app.JSONToStackInstructions
import ru.tsaplev.app.StackInstructionsToJSON
import ru.tsaplev.app.compilation.CompilationVisitor
import ru.tsaplev.app.compilation.optimize
import ru.tsaplev.app.execution.DataIO
import ru.tsaplev.app.execution.DataValue
import ru.tsaplev.app.execution.ExecutionVisitor
import ru.tsaplev.app.execution.stackMachine.StackMachine
import ru.tsaplev.app.translation.StackInstructionsTranslator
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@EnabledOnOs(value = [OS.LINUX], architectures = ["amd64", "x86_64"])
class NativeTranslationTest {
    private fun runNative(program: String, input: String = "", capacity: Int = 65536): Pair<Int, String> {
        val directory = Files.createTempDirectory("native-translation").toFile()
        try {
            val source = directory.resolve("program.s")
            val executable = directory.resolve("program")
            val stdin = directory.resolve("stdin")
            val stdout = directory.resolve("stdout")
            val diagnostics = directory.resolve("compiler.log")
            source.writeText(StackInstructionsTranslator(capacity).translate(JSONToStackInstructions(program)))
            stdin.writeText(input)
            val command = listOf(System.getProperty("native.cc"), source.path, System.getProperty("native.runtime"))
                .plus(if (java.lang.Boolean.getBoolean("native.sanitizers")) listOf("-fsanitize=address,undefined") else emptyList())
                .plus(listOf("-o", executable.path))
            val compiler = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(diagnostics).start()
            val compileExit = waitFor(compiler, "Native compiler")
            assertEquals(0, compileExit, diagnostics.readText())
            val process = ProcessBuilder(executable.path)
                .redirectInput(stdin).redirectErrorStream(true).redirectOutput(stdout).start()
            return waitFor(process, "Native program") to stdout.readText()
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun waitFor(process: Process, description: String): Int {
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("$description timed out")
        }
        return process.exitValue()
    }

    private fun assertRuntimeError(program: String, input: String = "") =
        assertEquals(1 to "Stack machine runtime error\n", runNative(program, input), program)

    @Test
    fun arithmeticUsesSigned32BitResultsAndWraps() {
        val cases = listOf(
            Triple("+", 8 to -3, 5),
            Triple("-", -7 to 9, -16),
            Triple("*", -2 to -4, 8),
            Triple("*", 0 to Int.MIN_VALUE, 0),
            Triple("/", -7 to 3, -2),
            Triple("/", 7 to -3, -2),
            Triple("/", 0 to 3, 0),
            Triple("%", -7 to 3, -1),
            Triple("%", 7 to -3, 1),
            Triple("/", Int.MIN_VALUE to -1, Int.MIN_VALUE),
            Triple("%", Int.MIN_VALUE to -1, 0),
            Triple("+", Int.MAX_VALUE to 1, Int.MIN_VALUE),
            Triple("-", Int.MIN_VALUE to 1, Int.MAX_VALUE),
            Triple("*", Int.MAX_VALUE to 2, -2),
        )
        val operations = cases.joinToString(",") { (op, operands, _) ->
            val (left, right) = operands
            """{"CONST":$left},{"CONST":$right},{"BINOP":"$op"},"WRITE""""
        }
        val nested = """{"CONST":7},{"CONST":3},{"BINOP":"-"},{"CONST":-2},{"BINOP":"*"},"WRITE""""
        val expected = (cases.map { it.third } + -8).joinToString("\n", postfix = "\n")
        assertEquals(0 to expected, runNative("[$operations,$nested]"))
        for (operator in listOf("/", "%")) {
            assertRuntimeError("""[{"CONST":1},{"CONST":0},{"BINOP":"$operator"},"WRITE"]""")
        }
    }

    @Test
    fun booleanOperationsNormalizeAllTruthValues() {
        val operators = listOf("&&", "||", "!!")
        val operands = listOf(0 to 0, -123 to 0, 0 to Int.MIN_VALUE, -7 to 56)
        val operations = operators.flatMap { op ->
            operands.map { (left, right) ->
                """{"CONST":$left},{"CONST":$right},{"BINOP":"$op"},"WRITE""""
            }
        }
        assertEquals(0 to "0\n0\n0\n1\n0\n1\n1\n1\n0\n1\n1\n1\n",
            runNative(operations.joinToString(",", "[", "]")))
        assertRuntimeError("""[{"CONST":0},{"STRING":"truthy"},{"BINOP":"&&"},"WRITE"]""")
    }

    @Test
    fun assemblyUsesDirectOperationsAndOneComparisonCallPerOperator() {
        val operators = listOf("+", "-", "*", "/", "%", "&&", "||", "!!", "<", "<=", ">", ">=", "==", "!=")
        val stack = operators.joinToString(",", "[", "]") {
            """{"CONST":1},{"CONST":2},{"BINOP":"$it"},"DROP""""
        }
        val lines = StackInstructionsTranslator().translate(JSONToStackInstructions(stack)).lineSequence()
            .map(String::trim).toList()
        assertFalse(lines.any { ".Lbinop" in it || ".Lconcat" in it })
        for (instruction in listOf("add eax, r13d", "sub eax, r13d", "imul eax, r13d",
            "cdq", "idiv r13d", "mov eax, edx", "and al, cl", "or al, cl",
            "setl al", "setle al", "setg al", "setge al", "sete al", "setne al")) {
            assertTrue(instruction in lines, instruction)
        }
        assertEquals(6, lines.count { it == "call .Lruntime_compare" })
    }

    @Test
    fun comparesEveryOperatorAndNestedValues() {
        assertEquals(0 to "1\n1\n1\n1\n1\n1\n1\n1\n0\n1\n1\n1\n1\n1\n1\n", runNative("""[
            {"CONST":-2147483648},{"CONST":2147483647},{"BINOP":"<"},"WRITE",
            {"CONST":-3},{"CONST":-3},{"BINOP":"<="},"WRITE",
            {"CONST":0},{"CONST":-1},{"BINOP":">"},"WRITE",
            {"CONST":0},{"CONST":0},{"BINOP":">="},"WRITE",
            {"CONST":-9},{"CONST":-9},{"BINOP":"=="},"WRITE",
            {"CONST":-9},{"CONST":9},{"BINOP":"!="},"WRITE",
            {"STRING":""},{"STRING":"a"},{"BINOP":"<"},"WRITE",
            {"STRING":"aa"},{"STRING":"a"},{"BINOP":">"},"WRITE",
            {"STRING":"b"},{"STRING":"a"},{"BINOP":"=="},"WRITE",
            {"ARRAY":0},{"ARRAY":0},{"BINOP":"=="},"WRITE",
            {"CONST":1},{"ARRAY":1},{"CONST":1},{"CONST":2},{"ARRAY":2},{"BINOP":"<"},"WRITE",
            {"STRING":"a"},{"ARRAY":1},{"ARRAY":1},{"STRING":"b"},{"ARRAY":1},{"ARRAY":1},{"BINOP":"<"},"WRITE",
            {"SEXP":["Zed",0]},{"SEXP":["aardvark",0]},{"BINOP":"<"},"WRITE",
            {"CONST":100},{"SEXP":["tag",1]},{"CONST":0},{"CONST":0},{"SEXP":["tag",2]},{"BINOP":"<"},"WRITE",
            {"ARRAY":0},{"SEXP":["tag",1]},{"ARRAY":0},{"SEXP":["tag",1]},{"BINOP":"=="},"WRITE"
        ]"""))
        assertRuntimeError("""[{"CONST":1},{"STRING":"1"},{"BINOP":"!="},"WRITE"]""")
        assertRuntimeError("""[{"CONST":1},{"ARRAY":1},{"STRING":"1"},{"ARRAY":1},{"BINOP":"=="},"WRITE"]""")
    }

    @Test
    fun readsAndWritesFromDifferentRecursiveFrames() {
        assertEquals(0 to "[]\n[1; {2}]\n-5\nnode(3)\n9\n", runNative("""[
            {"CONST":9},{"ST":"global"},{"CONST":1},{"CALL":"odd"},"DROP",
            {"LD":"global"},"WRITE",{"JMP":"end"},
            {"LABEL":"odd"},{"OPEN_FRAME":{"locals":2,"parameters":1}},
            "READ",{"ST":{"local":1}},{"LD":{"local":1}},"WRITE",
            {"LD":{"parameter":0}},{"CONST":0},{"BINOP":"=="},{"JNZ":"base"},
            {"LD":{"parameter":0}},{"CONST":1},{"BINOP":"-"},{"CONST":3},{"CALL":"even"},"LEAVE","RETURN",
            {"LABEL":"base"},{"CONST":3},{"SEXP":["node",1]},"WRITE",{"CONST":0},"LEAVE","RETURN",
            {"LABEL":"even"},{"OPEN_FRAME":{"locals":0,"parameters":2}},
            "READ","WRITE",{"LD":{"parameter":1}},{"CONST":3},{"BINOP":"!="},{"JNZ":"bad"},
            {"LD":{"parameter":0}},{"CALL":"odd"},"LEAVE","RETURN",
            {"LABEL":"bad"},"MF",
            {"LABEL":"end"}
        ]""", "[]\n[1; {2}]\n-5\n"))
    }

    @Test
    fun ioPreservesEmptyValuesEscapesAndConstructorIds() {
        val input = listOf("", "{}", "[ ]", " -2147483648 ", "+2147483647", "2147483648",
            """  bare words   """, """"a\n\r\t\"\\"""", "{4, [5]}", "007").joinToString("\n")
        val operations = List(8) { """"READ","WRITE"""" }.joinToString(",")
        val program = """[
            $operations, "READ", "DUP", "WRITE",
            {"CONST":4},{"CONST":5},{"ARRAY":1},{"SEXP":["nil",0]},{"SEXP":["cons",2]},{"SEXP":["cons",2]},
            {"BINOP":"=="},"WRITE",{"SEXP":["aardvark",0]},"WRITE",
            {"SEXP":["middle",0]},{"CONST":1},{"SEXP":["cons",2]},"WRITE","READ","WRITE"
        ]"""
        assertEquals(0 to "\n{}\n[]\n-2147483648\n2147483647\n2147483648\nbare words\na\n\r\t\"\\\n{4, [5]}\n1\naardvark()\ncons(middle(), 1)\n7\n",
            runNative(program, input))
    }

    @Test
    fun adaptsToLongLinesAndRejectsBadInputOrEof() {
        val longString = "hello".repeat(120)
        val numbers = (0..40).joinToString(", ")
        val input = "[$longString; [$numbers]]"
        val expected = input.replace(numbers, (0..40).joinToString("; "))
        assertEquals(0 to "$expected\n", runNative("""["READ","WRITE"]""", input))
        for (invalid in listOf("", "[1", "[1; 2}", "\"unterminated", "\"bad\\q\"", "\"x\" tail", "é")) {
            assertRuntimeError("""["READ","WRITE"]""", invalid)
        }
        assertRuntimeError("""["READ","DROP","READ","WRITE"]""", "1\n")
    }

    @Test
    fun indexedValuesFromReadCanBeMeasuredAndMutated() {
        assertEquals(0 to "2\n3\n[abc; {9, 4}]\n", runNative("""[
            "READ","DUP",{"ST":"array"},"DUP","LENGTH","WRITE",
            {"CONST":1},"ELEM","DUP",{"ST":"list"},{"CONST":0},"ELEM","WRITE",
            {"LD":"list"},{"CONST":0},{"CONST":9},"SET",{"LD":"array"},"WRITE"
        ]""", "[abc; {3, 4}]\n"))
    }

    @Test
    fun rejectsEveryConcatenation() {
        for (operands in listOf(
            """{"STRING":"a"},{"STRING":"b"}""",
            """{"STRING":"a"},{"CONST":1}""",
            """{"CONST":1},{"STRING":"a"}""",
            """{"ARRAY":0},{"ARRAY":0}""",
            """{"STRING":"a"},{"ARRAY":0}""",
            """{"SEXP":["x",0]},{"SEXP":["x",0]}""",
        )) {
            assertRuntimeError("""[$operands,{"BINOP":"+"},"WRITE"]""")
        }
    }

    @Test
    fun interpretedAndCompiledRecursionProduceTheSameResults() {
        val resource = assertNotNull(javaClass.getResource("/json/functions_recursive_factorial.json"))
        val ast = assertNotNull(GetJsonToAST().startParse(resource.readText()))
        assertDifferential(ast, listOf(720), listOf(6))
    }

    @Test
    fun patternBindingsAndOperandEvaluationOrderAgreeAcrossModes() {
        val left = ASTFuncDecl("left", emptyList(), ASTBlock(listOf(
            ASTFuncCall("write", constant(1)), ASTReturn(constant(10))
        )))
        val right = ASTFuncDecl("right", emptyList(), ASTBlock(listOf(
            ASTFuncCall("write", constant(2)), ASTReturn(constant(3))
        )))
        val difference = ASTBinOP("-", ASTFuncCall("left", emptyList()), ASTFuncCall("right", emptyList()))
        val pattern = ASTSwitch(ASTSExp("node", listOf(difference)), listOf(
            MatchPattern.SExpression("other", listOf(MatchPattern.Wirdcard())) to ASTFuncCall("write", constant(0)),
            MatchPattern.SExpression("node", listOf(MatchPattern.Bind("result", MatchPattern.Type("int")))) to
                ASTFuncCall("write", ASTVar("result"))
        ))
        assertDifferential(ASTScope(listOf(left, right), pattern), listOf(1, 2, 7))
    }

    private fun constant(value: Int) = ASTConst(DataValue.IntValue(value))

    private fun assertDifferential(ast: ASTNode, expected: List<Int>, input: List<Int> = emptyList()) {
        val astIO = IntegerIO(input)
        ast.visit(ExecutionVisitor(astIO))
        assertEquals(expected, astIO.output)

        val compiler = CompilationVisitor()
        ast.visit(compiler)
        val instructions = compiler.completeInstructions()
        for (compiled in listOf(instructions, optimize(instructions))) {
            val json = StackInstructionsToJSON(compiled).toString()
            val stackIO = IntegerIO(input)
            StackMachine().run(JSONToStackInstructions(json), stackIO)
            assertEquals(astIO.output, stackIO.output)
            val inputText = input.joinToString("\n", postfix = "\n")
            val expectedText = astIO.output.joinToString("\n", postfix = "\n")
            assertEquals(0 to expectedText, runNative(json, inputText))
        }
    }

    private class IntegerIO(input: List<Int>) : DataIO {
        private val input = ArrayDeque(input)
        val output = mutableListOf<Int>()

        override fun read() = DataValue.IntValue(input.removeFirst())

        override fun write(output: DataValue?, end: String) {
            this.output.add((output as DataValue.IntValue).value)
        }
    }

    @Test
    fun recursiveCallsRestoreParametersAndLocals() {
        val program = """[
            {"CONST":6},{"CALL":"fact"},"WRITE",{"JMP":"end"},
            {"LABEL":"fact"},{"OPEN_FRAME":{"locals":1,"parameters":1}},
            {"LD":{"parameter":0}},{"ST":{"local":0}},
            {"LD":{"local":0}},{"CONST":1},{"BINOP":"<="},{"JNZ":"base"},
            {"LD":{"local":0}},{"LD":{"parameter":0}},{"CONST":1},{"BINOP":"-"},
            {"CALL":"fact"},{"BINOP":"*"},"LEAVE","RETURN",
            {"LABEL":"base"},{"CONST":1},"LEAVE","RETURN",{"LABEL":"end"}
        ]"""
        assertEquals(0 to "720\n", runNative(program))
    }

    @Test
    fun parameterOrderGlobalsAndDuplicateLabels() {
        assertEquals(0 to "7\n9\n", runNative("""[
            {"CONST":9},{"ST":"global"},{"CONST":10},{"CONST":3},{"CALL":"subtract"},
            "WRITE",{"LD":"global"},"WRITE",{"JMP":"end"},
            {"LABEL":"subtract"},{"OPEN_FRAME":{"locals":0,"parameters":2}},
            {"LD":{"parameter":0}},{"LD":{"parameter":1}},{"BINOP":"-"},"LEAVE","RETURN",
            {"LABEL":"end"},"MF",{"LABEL":"end"}
        ]"""))
    }

    @Test
    fun referencesPatternsAndComparison() {
        val program = """[
            {"STRING":"abc"},"DUP",{"ST":"alias"},{"CONST":1},{"CONST":90},"SET",
            {"LD":"alias"},"WRITE",
            {"CONST":7},{"SEXP":["node",1]},"DUP",{"PATT":"Tag node 1"},"WRITE","WRITE",
            {"STRING":"abc"},{"STRING":"abd"},{"BINOP":"<"},"WRITE",
            {"CONST":-2147483648},{"CONST":-1},{"BINOP":"/"},"WRITE"
        ]"""
        assertEquals(0 to "aZc\n1\nnode(7)\n1\n-2147483648\n", runNative(program))
    }

    @Test
    fun readsNestedAsciiValuesAndLists() {
        assertEquals(0 to "[1; two; {-3, x}]\n-42\na\tb\n", runNative(
            """["READ","WRITE","READ","WRITE","READ","WRITE"]""",
            "[1, \"two\", {-3; \"x\"}]\n-42\n\"a\\tb\"\n"
        ))
    }

    @Test
    fun rejectsInvalidRuntimeOperations() {
        for (program in listOf(
            """["DROP"]""",
            """[{"LD":"missing"}]""",
            """[{"CONST":1},{"CONST":0},{"BINOP":"/"}]""",
            """[{"STRING":"a"},{"CONST":1},"ELEM"]""",
            """[{"STRING":"a"},{"CONST":0},{"CONST":128},"SET"]""",
            """[{"CONST":1},{"CONST":2}]"""
        )) assertEquals(1, runNative(program, capacity = 1).first)
        assertFailsWith<IllegalArgumentException> {
            StackInstructionsTranslator().translate(JSONToStackInstructions("""[{"STRING":"é"}]"""))
        }
    }
}
