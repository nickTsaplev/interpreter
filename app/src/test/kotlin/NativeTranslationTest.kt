import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import ru.tsaplev.app.JSONToStackInstructions
import ru.tsaplev.app.translation.StackInstructionsTranslator
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@EnabledOnOs(value = [OS.LINUX], architectures = ["amd64", "x86_64"])
class NativeTranslationTest {
    private fun runNative(program: String, input: String = "", capacity: Int = 65536): Pair<Int, String> {
        val directory = Files.createTempDirectory("native-translation").toFile()
        try {
            val source = directory.resolve("program.s")
            val executable = directory.resolve("program")
            source.writeText(StackInstructionsTranslator(capacity).translate(JSONToStackInstructions(program)))
            val command = listOf(System.getProperty("native.cc"), source.path, System.getProperty("native.runtime"))
                .plus(if (java.lang.Boolean.getBoolean("native.sanitizers")) listOf("-fsanitize=address,undefined") else emptyList())
                .plus(listOf("-o", executable.path))
            val compiler = ProcessBuilder(command).redirectErrorStream(true).start()
            val diagnostics = compiler.inputStream.bufferedReader().readText()
            assertEquals(0, compiler.waitFor(), diagnostics)
            val process = ProcessBuilder(executable.path).redirectErrorStream(true).start()
            process.outputStream.bufferedWriter().use { it.write(input) }
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            check(finished) { "Native program timed out" }
            return process.exitValue() to process.inputStream.bufferedReader().readText()
        } finally {
            directory.deleteRecursively()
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
