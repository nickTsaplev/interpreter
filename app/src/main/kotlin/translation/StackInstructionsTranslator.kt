package ru.tsaplev.app.translation

import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.execution.stackMachine.MachineInstruction

/** Emits GNU assembler (Intel syntax) for Linux x86-64. Link with the C runtime. */
class StackInstructionsTranslator(private val operandStackCapacity: Int = 65536) {
    init {
        require(operandStackCapacity > 0) { "Operand stack capacity must be positive" }
    }

    fun mapSExpressionTags(instructions: List<MachineInstruction>): Map<String, Int> =
        instructions.filterIsInstance<MachineInstruction.SEXP>().map { it.name }
            .plus(instructions.filterIsInstance<MachineInstruction.PATT>().mapNotNull {
                if (it.pattern in listOf("int", "string", "array", "sexp")) null
                else it.pattern.split(' ').also { fields ->
                    require(fields.size == 3 && fields[2].toIntOrNull()?.let { n -> n >= 0 } == true) {
                        "Invalid pattern: ${it.pattern}"
                    }
                }[1]
            }).distinct().sorted().withIndex().associate { it.value to it.index }

    fun translate(instructions: List<MachineInstruction>): String {
        val names = (mapSExpressionTags(instructions).keys + listOf("cons", "nil")).sorted()
        val tags = names.withIndex().associate { it.value to it.index }
        val labels = instructions.withIndex().filter { it.value is MachineInstruction.LABEL }
            .associate { (it.value as MachineInstruction.LABEL).label to it.index }
        val globals = instructions.mapNotNull {
            when (it) {
                is MachineInstruction.LD -> it.loc as? Location.Global
                is MachineInstruction.ST -> it.loc as? Location.Global
                else -> null
            }
        }.map { it.name }.distinct().withIndex().associate { it.value to it.index }
        fun target(name: String) = ".Lins${requireNotNull(labels[name]) { "Unknown label: $name" }}"
        return buildString {
            fun emit(text: String) {
                for (line in text.trimIndent().lineSequence()) {
                    if (line.isNotEmpty() && !line.startsWith('.') && !line.endsWith(':')) append("    ")
                    appendLine(line)
                }
            }
            fun pop(register: String = "rax") {
                emit("call .Lpop")
                if (register != "rax") emit("mov $register, rax")
            }
            fun push() { emit("call .Lpush") }
            fun slot(location: Location): String = when (location) {
                is Location.Global -> "[r14 - ${8 * (globals.getValue(location.name) + 1)}]"
                is Location.Local -> {
                    require(location.index >= 0)
                    emit("""
                        test rbp, rbp
                        jz .Lerror
                        cmp QWORD PTR [rbp - 8], ${location.index}
                        jbe .Lerror
                    """)
                    "[rbp - ${32L + 8L * location.index}]"
                }
                is Location.Parameter -> {
                    require(location.index >= 0)
                    emit("""
                        test rbp, rbp
                        jz .Lerror
                        cmp QWORD PTR [rbp - 16], ${location.index}
                        jbe .Lerror
                        mov rdx, [rbp - 8]
                        neg rdx
                        lea rdx, [rbp + rdx * 8]
                    """)
                    "[rdx - ${32L + 8L * location.index}]"
                }
            }
            emit("""
                .intel_syntax noprefix
                .section .bss
                .balign 16
                .Lstack: .zero ${operandStackCapacity.toLong() * 8}
                .Lstack_end:
                .Lcall_depth: .quad 0
                .section .rodata
                .Lmatch_error_message: .asciz "Match failed"
                .section .text
                .globl main
                main:
                push rbp
                mov rbp, rsp
                push r12
                push r13
                push r14
                push r15
                push rbx
                mov r14, rsp
                sub rsp, ${(globals.size * 8 + 15) / 16 * 16}
                mov rdi, rsp
                mov ecx, ${(globals.size * 8 + 15) / 16 * 2}
                mov rax, -1
                rep stosq
                lea r15, [rip + .Lstack]
                xor ebp, ebp
                xor ebx, ebx
            """)
            instructions.forEachIndexed { index, instruction ->
                when (instruction) {
                    is MachineInstruction.CONST -> {
                        emit("mov eax, ${instruction.value}")
                        push()
                    }
                    is MachineInstruction.STRING -> {
                        require(instruction.value.all { it.code <= 127 }) { "String literals must be ASCII" }
                        emit("""
                            mov rdi, ${instruction.value.length + 8L}
                            call .Lruntime_alloc
                            mov QWORD PTR [rax], ${instruction.value.length}
                        """)
                        instruction.value.forEachIndexed { i, c -> emit("mov BYTE PTR [rax + ${i + 8}], ${c.code}") }
                        emit("""
                            mov rdx, 0x2000000000000
                            or rax, rdx
                        """)
                        push()
                    }
                    is MachineInstruction.ARRAY, is MachineInstruction.SEXP -> {
                        val sexp = instruction as? MachineInstruction.SEXP
                        val size = sexp?.size ?: (instruction as MachineInstruction.ARRAY).size
                        require(size >= 0) { "Negative collection size" }
                        require(size <= operandStackCapacity) { "Collection exceeds operand stack capacity" }
                        emit("""
                            mov rdi, ${8L + size.toLong() * 8}
                            call .Lruntime_alloc
                            mov r12, rax
                        """)
                        if (sexp == null) {
                            emit("mov QWORD PTR [r12], $size")
                        } else {
                            emit("""
                                mov DWORD PTR [r12], ${tags.getValue(sexp.name)}
                                mov DWORD PTR [r12 + 4], $size
                            """)
                        }
                        for (i in (0 until size).reversed()) {
                            pop()
                            emit("mov [r12 + ${8L + 8L * i}], rax")
                        }
                        val tag = if (sexp == null) 1L else 3L
                        emit("""
                            mov rax, r12
                            mov rdx, ${tag shl 48}
                            or rax, rdx
                        """)
                        push()
                    }
                    is MachineInstruction.DUP -> {
                        pop()
                        push()
                        push()
                    }
                    is MachineInstruction.DROP -> pop()
                    is MachineInstruction.LD -> {
                        val address = slot(instruction.loc)
                        emit("""
                            mov rax, $address
                            cmp rax, -1
                            je .Lerror
                        """)
                        push()
                    }
                    is MachineInstruction.ST -> {
                        pop("r13")
                        val address = slot(instruction.loc)
                        emit("mov $address, r13")
                    }
                    is MachineInstruction.LABEL -> emit(".Lins$index:")
                    is MachineInstruction.SCOPE, is MachineInstruction.ENTER -> Unit
                    is MachineInstruction.JMP -> emit("jmp ${target(instruction.label)}")
                    is MachineInstruction.JZ, is MachineInstruction.JNZ -> {
                        val jump = if (instruction is MachineInstruction.JZ) {
                            "jz ${target(instruction.label)}"
                        } else {
                            "jnz ${target((instruction as MachineInstruction.JNZ).label)}"
                        }
                        pop()
                        emit("""
                            call .Lint
                            test eax, eax
                            $jump
                        """)
                    }
                    is MachineInstruction.CALL -> emit("""
                        push rbx
                        mov rbx, rbp
                        inc QWORD PTR [rip + .Lcall_depth]
                        call ${target(instruction.name)}
                        dec QWORD PTR [rip + .Lcall_depth]
                        pop rbx
                    """)
                    is MachineInstruction.OPEN_FRAME -> {
                        val count = instruction.localCount.toLong() + instruction.parameterCount
                        require(count <= (Int.MAX_VALUE - 48L) / 8) { "Frame too large" }
                        emit("""
                            cmp rbp, rbx
                            jne .Lerror
                            push rbp
                            mov rbp, rsp
                            sub rsp, ${24 + count * 8}
                            mov QWORD PTR [rbp - 8], ${instruction.localCount}
                            mov QWORD PTR [rbp - 16], ${instruction.parameterCount}
                        """)
                        for (i in 0 until instruction.localCount) emit("mov QWORD PTR [rbp - ${32L + i * 8L}], -1")
                        for (i in (0 until instruction.parameterCount).reversed()) {
                            pop()
                            emit("mov [rbp - ${32L + (instruction.localCount.toLong() + i) * 8}], rax")
                        }
                    }
                    is MachineInstruction.LEAVE -> emit("""
                        cmp rbp, rbx
                        je .Lerror
                        leave
                    """)
                    is MachineInstruction.RETURN -> emit("""
                        cmp QWORD PTR [rip + .Lcall_depth], 0
                        je .Lerror
                        cmp rbp, rbx
                        jne .Lerror
                        ret
                    """)
                    is MachineInstruction.ELEM -> {
                        emit("call .Lelem")
                        push()
                    }
                    is MachineInstruction.SET -> emit("""
                        call .Lpop
                        mov r13, rax
                        call .Lelem_address
                        cmp ecx, 2
                        je .Lset_char$index
                        mov [rdx], r13
                        jmp .Lset_done$index
                        .Lset_char$index:
                        mov rax, r13
                        call .Lint
                        cmp eax, 127
                        ja .Lerror
                        mov [rdx], al
                        .Lset_done$index:
                    """)
                    is MachineInstruction.LENGTH -> {
                        pop()
                        emit("""
                            call .Llength
                            mov eax, edx
                        """)
                        push()
                    }
                    is MachineInstruction.PATT -> {
                        pop()
                        val type = listOf("int", "array", "string", "sexp").indexOf(instruction.pattern)
                        emit("""
                            mov rdx, rax
                            shr rdx, 48
                            xor ecx, ecx
                        """)
                        if (type >= 0) {
                            emit("""
                                cmp edx, $type
                                sete cl
                            """)
                        } else {
                            val fields = instruction.pattern.split(' ')
                            emit("""
                                cmp edx, 3
                                jne .Lpatt$index
                                shl rax, 16
                                shr rax, 16
                                cmp DWORD PTR [rax], ${tags.getValue(fields[1])}
                                jne .Lpatt$index
                                cmp DWORD PTR [rax + 4], ${fields[2].toInt()}
                                sete cl
                                .Lpatt$index:
                            """)
                        }
                        emit("mov eax, ecx")
                        push()
                    }
                    is MachineInstruction.BINOP -> {
                        pop("r13")
                        pop()
                        emitBinaryOperation(instruction.op, index, ::emit)
                        push()
                    }
                    is MachineInstruction.READ -> {
                        emit("""
                            lea rdi, [rip + .Lconstructors]
                            call .Lruntime_read
                        """)
                        push()
                    }
                    is MachineInstruction.WRITE -> {
                        pop()
                        emit("""
                            mov rdi, rax
                            lea rsi, [rip + .Lconstructors]
                            call .Lruntime_write
                        """)
                    }
                    is MachineInstruction.MF -> emit("""
                        lea rdi, [rip + .Lmatch_error_message]
                        jmp .Lfail
                    """)
                }
            }
            emit("""
                cmp QWORD PTR [rip + .Lcall_depth], 0
                jne .Lerror
                xor eax, eax
                mov rsp, r14
                pop rbx
                pop r15
                pop r14
                pop r13
                pop r12
                pop rbp
                ret
            """)
            emitNativeRuntime(::emit)
            emitConstructorTable(tags, ::emit)
            emit(".section .note.GNU-stack,\"\",@progbits")
        }
    }

    private fun emitBinaryOperation(operator: String, index: Int, emit: (String) -> Unit) {
        val condition = when (operator) {
            "<" -> "l"
            "<=" -> "le"
            ">" -> "g"
            ">=" -> "ge"
            "==" -> "e"
            "!=" -> "ne"
            else -> null
        }
        if (condition != null) {
            emit("""
                mov rdi, rax
                mov rsi, r13
                call .Lruntime_compare
                test eax, eax
                set$condition al
                movzx eax, al
            """)
            return
        }

        emit("""
            call .Lint
            mov rcx, r13
            shr rcx, 32
            jnz .Lerror
        """)
        when (operator) {
            "+" -> emit("add eax, r13d")
            "-" -> emit("sub eax, r13d")
            "*" -> emit("imul eax, r13d")
            "/", "%" -> {
                emit("""
                    test r13d, r13d
                    jz .Lerror
                    cmp eax, 0x80000000
                    jne .Ldivide$index
                    cmp r13d, -1
                    jne .Ldivide$index
                    xor edx, edx
                    jmp .Lquotient$index
                    .Ldivide$index:
                    cdq
                    idiv r13d
                    .Lquotient$index:
                """)
                if (operator == "%") emit("mov eax, edx")
            }
            "&&", "||", "!!" -> {
                val instruction = if (operator == "&&") "and" else "or"
                emit("""
                    test eax, eax
                    setne al
                    test r13d, r13d
                    setne cl
                    $instruction al, cl
                    movzx eax, al
                """)
            }
            else -> throw IllegalArgumentException("Unknown binary operator: $operator")
        }
    }
}
